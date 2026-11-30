package net.veyrion.identity.core;

import net.veyrion.identity.core.Models.*;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/** All identity business rules. Every mutating call is one DB transaction; permissions are verified here, server side. */
public final class IdentityService {
    @FunctionalInterface private interface Body<T> { T run(Connection c) throws SQLException; }
    private final Db db; private final Clock clock; private final Settings cfg;
    public IdentityService(Db db, Clock clock, Settings cfg) { this.db = db; this.clock = clock; this.cfg = cfg; }
    public Clock clock() { return clock; }
    public Settings settings() { return cfg; }
    private long now() { return clock.millis(); }
    public LocalDate today() { return Instant.ofEpochMilli(now()).atZone(ZoneOffset.UTC).toLocalDate(); }

    private <T> Result<T> run(Body<T> b) {
        try { return Result.ok(db.tx(b::run)); }
        catch (Biz e) { return Result.err(e.code, e.getMessage()); }
        catch (SQLException e) { return Result.err("DB_ERROR", "Terjadi kesalahan basis data. Hubungi admin."); }
        catch (RuntimeException e) { return Result.err("ERROR", "Terjadi kesalahan internal."); }
    }
    private <T> Result<T> read(Body<T> b) {
        try { return Result.ok(db.read(b::run)); }
        catch (Biz e) { return Result.err(e.code, e.getMessage()); }
        catch (SQLException e) { return Result.err("DB_ERROR", "Terjadi kesalahan basis data."); }
    }
    private <T> T readOr(Body<T> b, T fallback) { Result<T> r = read(b); return r.ok() ? r.value() : fallback; }

    // ---------- mappers ----------
    private static UUID u(String s) { return s == null ? null : UUID.fromString(s); }
    private static long l(ResultSet r, String c) throws SQLException { long v = r.getLong(c); return r.wasNull() ? 0 : v; }
    private static Citizen citizen(ResultSet r) throws SQLException {
        return new Citizen(r.getString("id_number"), u(r.getString("uuid")), r.getString("name"), LocalDate.parse(r.getString("birth")),
                Race.valueOf(r.getString("race")), Status.valueOf(r.getString("status")), r.getLong("issued_at"), l(r, "revoked_at"), r.getString("revoke_reason"));
    }
    private static Application app(ResultSet r) throws SQLException {
        return new Application(r.getInt("id"), u(r.getString("uuid")), r.getString("name"), LocalDate.parse(r.getString("birth")), Race.valueOf(r.getString("race")),
                r.getString("status"), r.getLong("created_at"), r.getLong("expires_at"), u(r.getString("decided_by")), l(r, "decided_at"), r.getString("reject_reason"), r.getString("id_number"));
    }
    private static NameChange nc(ResultSet r) throws SQLException {
        return new NameChange(r.getInt("id"), r.getString("id_number"), r.getString("old_name"), r.getString("new_name"), r.getString("status"),
                r.getLong("requested_at"), l(r, "decided_at"), u(r.getString("decided_by")), r.getString("reject_reason"));
    }
    private static Appeal appeal(ResultSet r) throws SQLException {
        return new Appeal(r.getInt("id"), u(r.getString("uuid")), r.getString("id_number"), r.getString("text"), r.getString("status"),
                r.getLong("created_at"), l(r, "decided_at"), u(r.getString("decided_by")), r.getString("note"));
    }
    private static HistoryEntry hist(ResultSet r) throws SQLException {
        return new HistoryEntry(r.getLong("id"), r.getLong("at"), r.getString("id_number"), u(r.getString("uuid")), r.getString("type"), r.getString("detail"), u(r.getString("actor")));
    }
    private static AuditEntry audit(ResultSet r) throws SQLException {
        return new AuditEntry(r.getLong("id"), r.getLong("at"), u(r.getString("actor")), r.getString("actor_name"), r.getString("action"), u(r.getString("target")), r.getString("id_number"), r.getString("detail"));
    }

    // ---------- roles / permissions ----------
    /** Role of a player; adminPermission comes from the server permission system, trusted from the database. */
    public Actor actorFor(UUID uuid, String name, boolean adminPermission) {
        if (adminPermission) return new Actor(uuid, name, Role.ADMIN);
        boolean t = readOr(c -> Db.one(c, "SELECT 1 FROM trusted WHERE uuid=?", r -> 1, uuid).isPresent(), false);
        return new Actor(uuid, name, t ? Role.TRUSTED : Role.NONE);
    }
    public boolean isTrusted(UUID uuid) { return readOr(c -> Db.one(c, "SELECT 1 FROM trusted WHERE uuid=?", r -> 1, uuid).isPresent(), false); }
    private void need(Connection c, Actor a, boolean adminOnly) throws SQLException {
        if (a == null || a.role() == Role.NONE) throw new Biz("NO_PERMISSION", "Kamu tidak memiliki izin untuk tindakan ini.");
        if (a.role() == Role.TRUSTED) {
            if (adminOnly) throw new Biz("NO_PERMISSION", "Hanya admin yang dapat melakukan tindakan ini.");
            if (Db.one(c, "SELECT 1 FROM trusted WHERE uuid=?", r -> 1, a.uuid()).isEmpty())
                throw new Biz("NO_PERMISSION", "Status trusted staff kamu sudah dicabut.");
        }
    }
    private void log(Connection c, Actor a, String action, UUID target, String idNumber, String detail) throws SQLException {
        Db.exec(c, "INSERT INTO audit_log(at,actor,actor_name,action,target,id_number,detail) VALUES(?,?,?,?,?,?,?)",
                now(), a == null ? null : a.uuid(), a == null ? "SYSTEM" : a.name(), action, target, idNumber, detail == null ? "" : detail);
    }
    private void hist(Connection c, String idNumber, UUID uuid, String type, String detail, UUID actor) throws SQLException {
        Db.exec(c, "INSERT INTO history(at,id_number,uuid,type,detail,actor) VALUES(?,?,?,?,?,?)", now(), idNumber, uuid, type, detail, actor);
    }
    private void notify(Connection c, UUID uuid, String text) throws SQLException {
        Db.exec(c, "INSERT INTO notifications(uuid,text,created_at) VALUES(?,?,?)", uuid, text, now());
    }
    public List<String> takeNotifications(UUID uuid) {
        Result<List<String>> r = run(c -> {
            List<String> l = Db.list(c, "SELECT text FROM notifications WHERE uuid=? ORDER BY id", x -> x.getString(1), uuid);
            Db.exec(c, "DELETE FROM notifications WHERE uuid=?", uuid); return l; });
        return r.ok() ? r.value() : List.of();
    }

    public Result<Void> trust(Actor a, UUID target, String targetName) {
        return run(c -> { need(c, a, true);
            if (Db.exec(c, "INSERT OR IGNORE INTO trusted(uuid,name,added_by,added_at) VALUES(?,?,?,?)", target, targetName, a.uuid(), now()) == 0)
                throw new Biz("ALREADY", targetName + " sudah menjadi trusted staff.");
            log(c, a, "TRUST", target, null, targetName); return null; });
    }
    public Result<Void> untrust(Actor a, UUID target, String targetName) {
        return run(c -> { need(c, a, true);
            if (Db.exec(c, "DELETE FROM trusted WHERE uuid=?", target) == 0) throw new Biz("NOT_TRUSTED", targetName + " bukan trusted staff.");
            log(c, a, "UNTRUST", target, null, targetName); return null; });
    }

    // ---------- lookups ----------
    public Optional<Citizen> activeCitizen(UUID uuid) { return readOr(c -> Db.one(c, "SELECT * FROM citizens WHERE uuid=? AND status='ACTIVE'", IdentityService::citizen, uuid), Optional.empty()); }
    public Optional<Citizen> citizen(String idNumber) { return readOr(c -> Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber), Optional.empty()); }
    public Optional<Citizen> latestCitizen(UUID uuid) { return readOr(c -> Db.one(c, "SELECT * FROM citizens WHERE uuid=? ORDER BY issued_at DESC, id_number DESC", IdentityService::citizen, uuid), Optional.empty()); }
    public boolean isBlocked(UUID uuid) { return readOr(c -> Db.one(c, "SELECT 1 FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> 1, uuid).isPresent(), false); }
    public Optional<Block> activeBlock(UUID uuid) {
        return readOr(c -> Db.one(c, "SELECT * FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> new Block(r.getInt("id"), u(r.getString("uuid")), r.getString("id_number"), r.getString("reason"), u(r.getString("created_by")), r.getLong("created_at")), uuid), Optional.empty());
    }
    public Optional<Invite> invite(UUID uuid) {
        return readOr(c -> Db.one(c, "SELECT * FROM invites WHERE uuid=? AND expires_at>?", r -> new Invite(u(r.getString("uuid")), u(r.getString("started_by")), r.getLong("created_at"), r.getLong("expires_at")), uuid, now()), Optional.empty());
    }
    public Optional<Application> pendingApplication(UUID uuid) { expirePending(); return readOr(c -> Db.one(c, "SELECT * FROM applications WHERE uuid=? AND status='PENDING'", IdentityService::app, uuid), Optional.empty()); }
    public Optional<Application> application(int id) { return readOr(c -> Db.one(c, "SELECT * FROM applications WHERE id=?", IdentityService::app, id), Optional.empty()); }
    public List<Application> pendingApplications(int offset, int limit) {
        expirePending(); return readOr(c -> Db.list(c, "SELECT * FROM applications WHERE status='PENDING' ORDER BY id LIMIT ? OFFSET ?", IdentityService::app, limit, offset), List.of());
    }
    public int countPending() { expirePending(); return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM applications WHERE status='PENDING'", r -> r.getInt(1)).orElse(0), 0); }
    private static String like(String q) { return "%" + q.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"; }
    public List<Citizen> citizens(String query, int offset, int limit) {
        String q = query == null ? "" : query.trim();
        return readOr(c -> q.isEmpty() ? Db.list(c, "SELECT * FROM citizens ORDER BY id_number LIMIT ? OFFSET ?", IdentityService::citizen, limit, offset)
                : Db.list(c, "SELECT * FROM citizens WHERE lower(name) LIKE ? ESCAPE '\\' OR lower(id_number) LIKE ? ESCAPE '\\' OR lower(uuid) LIKE ? ESCAPE '\\' ORDER BY id_number LIMIT ? OFFSET ?",
                IdentityService::citizen, like(q), like(q), like(q), limit, offset), List.of());
    }
    public int countCitizens(String query) {
        String q = query == null ? "" : query.trim();
        return readOr(c -> q.isEmpty() ? Db.one(c, "SELECT COUNT(*) FROM citizens", r -> r.getInt(1)).orElse(0)
                : Db.one(c, "SELECT COUNT(*) FROM citizens WHERE lower(name) LIKE ? ESCAPE '\\' OR lower(id_number) LIKE ? ESCAPE '\\' OR lower(uuid) LIKE ? ESCAPE '\\'", r -> r.getInt(1), like(q), like(q), like(q)).orElse(0), 0);
    }

    // ---------- name availability ----------
    private boolean nameTaken(Connection c, String key, UUID exceptApplicantUuid, String exceptIdNumber) throws SQLException {
        if (Db.one(c, "SELECT 1 FROM used_names WHERE name_key=?", r -> 1, key).isPresent()) return true;
        if (Db.one(c, "SELECT 1 FROM applications WHERE name_key=? AND status='PENDING' AND uuid<>?", r -> 1, key, exceptApplicantUuid == null ? "" : exceptApplicantUuid.toString()).isPresent()) return true;
        return Db.one(c, "SELECT 1 FROM name_changes WHERE new_key=? AND status='PENDING' AND id_number<>?", r -> 1, key, exceptIdNumber == null ? "" : exceptIdNumber).isPresent();
    }
    /** Validation + uniqueness check, usable by UI before submitting. */
    public Result<String> checkName(String raw, UUID applicant, String exceptIdNumber) {
        return read(c -> { String n = NameRules.validate(raw);
            if (nameTaken(c, NameRules.key(n), applicant, exceptIdNumber)) throw new Biz("NAME_TAKEN", "Nama \"" + n + "\" sudah digunakan atau pernah diterbitkan.");
            return n; });
    }

    // ---------- registration ----------
    public Result<Void> startRegistration(Actor staff, UUID target, String targetName) {
        return run(c -> { need(c, staff, false); expire(c);
            if (Db.one(c, "SELECT 1 FROM citizens WHERE uuid=? AND status='ACTIVE'", r -> 1, target).isPresent()) throw new Biz("ALREADY_CITIZEN", targetName + " sudah memiliki KTP aktif.");
            if (Db.one(c, "SELECT 1 FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> 1, target).isPresent()) throw new Biz("BLOCKED", targetName + " diblokir dari pengajuan KTP (pencabutan permanen).");
            if (Db.one(c, "SELECT 1 FROM applications WHERE uuid=? AND status='PENDING'", r -> 1, target).isPresent()) throw new Biz("PENDING_EXISTS", targetName + " masih memiliki pengajuan yang menunggu keputusan.");
            Db.exec(c, "INSERT OR REPLACE INTO invites(uuid,started_by,created_at,expires_at) VALUES(?,?,?,?)", target, staff.uuid(), now(), now() + cfg.pendingHours() * 3_600_000L);
            hist(c, null, target, "REGISTRATION_STARTED", "Pendaftaran dimulai oleh " + staff.name(), staff.uuid());
            log(c, staff, "REGISTRATION_START", target, null, targetName); return null; });
    }
    public Result<Application> submitApplication(UUID uuid, String nameRaw, String birthRaw, Race race) {
        return run(c -> { expire(c);
            if (race == null) throw new Biz("BAD_RACE", "Ras wajib dipilih.");
            if (Db.one(c, "SELECT 1 FROM invites WHERE uuid=? AND expires_at>?", r -> 1, uuid, now()).isEmpty()) throw new Biz("NO_INVITE", "Tidak ada pendaftaran aktif. Minta staff memulai pendaftaran.");
            if (Db.one(c, "SELECT 1 FROM citizens WHERE uuid=? AND status='ACTIVE'", r -> 1, uuid).isPresent()) throw new Biz("ALREADY_CITIZEN", "Kamu sudah memiliki KTP aktif.");
            if (Db.one(c, "SELECT 1 FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> 1, uuid).isPresent()) throw new Biz("BLOCKED", "Kamu diblokir dari pengajuan KTP.");
            if (Db.one(c, "SELECT 1 FROM applications WHERE uuid=? AND status='PENDING'", r -> 1, uuid).isPresent()) throw new Biz("PENDING_EXISTS", "Kamu masih memiliki pengajuan yang menunggu.");
            String name = NameRules.validate(nameRaw); LocalDate birth = AgeCalc.parse(birthRaw, today());
            if (nameTaken(c, NameRules.key(name), uuid, null)) throw new Biz("NAME_TAKEN", "Nama \"" + name + "\" sudah digunakan atau pernah diterbitkan.");
            long id = Db.insertId(c, "INSERT INTO applications(uuid,name,name_key,birth,race,status,created_at,expires_at) VALUES(?,?,?,?,?,'PENDING',?,?)",
                    uuid, name, NameRules.key(name), birth.toString(), race, now(), now() + cfg.pendingHours() * 3_600_000L);
            Db.exec(c, "DELETE FROM invites WHERE uuid=?", uuid);
            hist(c, null, uuid, "APPLICATION_SUBMITTED", "Pengajuan KTP atas nama " + name, uuid);
            log(c, new Actor(uuid, "(warga)", Role.NONE), "APPLICATION_SUBMIT", uuid, null, name);
            return Db.one(c, "SELECT * FROM applications WHERE id=?", IdentityService::app, id).orElseThrow(); });
    }
    private int expire(Connection c) throws SQLException {
        int n = Db.exec(c, "UPDATE applications SET status='EXPIRED', decided_at=? WHERE status='PENDING' AND expires_at<=?", now(), now());
        Db.exec(c, "DELETE FROM invites WHERE expires_at<=?", now()); return n;
    }
    public int expirePending() { Result<Integer> r = run(this::expire); return r.ok() ? r.value() : 0; }

    public Result<Citizen> approve(Actor staff, int appId) {
        return run(c -> { need(c, staff, false); expire(c);
            Application a = Db.one(c, "SELECT * FROM applications WHERE id=?", IdentityService::app, appId).orElseThrow(() -> new Biz("NOT_FOUND", "Pengajuan tidak ditemukan."));
            if (!a.status().equals("PENDING")) throw new Biz("NOT_PENDING", "Pengajuan ini sudah " + a.status().toLowerCase(Locale.ROOT) + ".");
            if (Db.one(c, "SELECT 1 FROM citizens WHERE uuid=? AND status='ACTIVE'", r -> 1, a.uuid()).isPresent()) throw new Biz("ALREADY_CITIZEN", "Pemohon sudah memiliki KTP aktif.");
            if (Db.one(c, "SELECT 1 FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> 1, a.uuid()).isPresent()) throw new Biz("BLOCKED", "Pemohon diblokir.");
            String key = NameRules.key(a.name());
            if (Db.one(c, "SELECT 1 FROM used_names WHERE name_key=?", r -> 1, key).isPresent()) throw new Biz("NAME_TAKEN", "Nama sudah digunakan oleh KTP lain.");
            Db.exec(c, "UPDATE seq SET value=value+1 WHERE name='identity'");
            int n = Db.one(c, "SELECT value FROM seq WHERE name='identity'", r -> r.getInt(1)).orElseThrow();
            String idNumber = String.format("VYR-%06d", n);
            Db.exec(c, "INSERT INTO citizens(id_number,uuid,name,name_key,birth,race,status,issued_at) VALUES(?,?,?,?,?,?,'ACTIVE',?)", idNumber, a.uuid(), a.name(), key, a.birth().toString(), a.race(), now());
            Db.exec(c, "INSERT INTO used_names(name_key,name,id_number,used_at) VALUES(?,?,?,?)", key, a.name(), idNumber, now());
            Db.exec(c, "UPDATE applications SET status='APPROVED', decided_by=?, decided_at=?, id_number=? WHERE id=?", staff.uuid(), now(), idNumber, appId);
            hist(c, idNumber, a.uuid(), "APPROVED", "Pengajuan disetujui oleh " + staff.name(), staff.uuid());
            hist(c, idNumber, a.uuid(), "ISSUED", "KTP " + idNumber + " diterbitkan atas nama " + a.name(), staff.uuid());
            log(c, staff, "APPLICATION_APPROVE", a.uuid(), idNumber, a.name());
            notify(c, a.uuid(), "KTP Veyrion-mu telah disetujui! Nomor identitas: " + idNumber);
            return Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber).orElseThrow(); });
    }
    public Result<Void> reject(Actor staff, int appId, String reason) {
        return run(c -> { need(c, staff, false); expire(c);
            String rs = reason == null ? "" : reason.trim();
            if (rs.isEmpty()) throw new Biz("REASON_REQUIRED", "Alasan penolakan wajib diisi.");
            if (rs.length() > 200) throw new Biz("REASON_LONG", "Alasan maksimal 200 karakter.");
            Application a = Db.one(c, "SELECT * FROM applications WHERE id=?", IdentityService::app, appId).orElseThrow(() -> new Biz("NOT_FOUND", "Pengajuan tidak ditemukan."));
            if (!a.status().equals("PENDING")) throw new Biz("NOT_PENDING", "Pengajuan ini sudah " + a.status().toLowerCase(Locale.ROOT) + ".");
            Db.exec(c, "UPDATE applications SET status='REJECTED', decided_by=?, decided_at=?, reject_reason=? WHERE id=?", staff.uuid(), now(), rs, appId);
            hist(c, null, a.uuid(), "REJECTED", "Pengajuan ditolak oleh " + staff.name() + ": " + rs, staff.uuid());
            log(c, staff, "APPLICATION_REJECT", a.uuid(), null, rs);
            notify(c, a.uuid(), "Pengajuan KTP-mu ditolak. Alasan: " + rs); return null; });
    }

    // ---------- edit / revoke ----------
    private static String snap(Citizen z) { return "nama=" + z.name() + ";lahir=" + AgeCalc.format(z.birth()) + ";ras=" + z.race().label; }
    public Result<Citizen> edit(Actor staff, String idNumber, String newName, String newBirth, Race newRace) {
        return run(c -> { need(c, staff, false);
            Citizen z = Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber).orElseThrow(() -> new Biz("NOT_FOUND", "Warga tidak ditemukan."));
            if (z.status() != Status.ACTIVE) throw new Biz("NOT_ACTIVE", "Hanya KTP aktif yang dapat diedit.");
            String name = z.name(); LocalDate birth = z.birth(); Race race = z.race();
            if (newName != null) { String n = NameRules.validate(newName);
                if (!n.equals(z.name())) {
                    String k = NameRules.key(n);
                    if (!k.equals(z.name().toLowerCase(Locale.ROOT))) {
                        if (nameTaken(c, k, null, z.idNumber())) throw new Biz("NAME_TAKEN", "Nama \"" + n + "\" sudah digunakan atau pernah diterbitkan.");
                        Db.exec(c, "INSERT INTO used_names(name_key,name,id_number,used_at) VALUES(?,?,?,?)", k, n, z.idNumber(), now());
                    }
                    name = n; } }
            if (newBirth != null) birth = AgeCalc.parse(newBirth, today());
            if (newRace != null) race = newRace;
            if (name.equals(z.name()) && birth.equals(z.birth()) && race == z.race()) throw new Biz("NO_CHANGE", "Tidak ada perubahan data.");
            Db.exec(c, "UPDATE citizens SET name=?, name_key=?, birth=?, race=? WHERE id_number=?", name, NameRules.key(name), birth.toString(), race, idNumber);
            Citizen after = new Citizen(z.idNumber(), z.uuid(), name, birth, race, z.status(), z.issuedAt(), 0, null);
            Db.exec(c, "INSERT INTO identity_edits(id_number,staff,at,before_data,after_data) VALUES(?,?,?,?,?)", idNumber, staff.uuid(), now(), snap(z), snap(after));
            hist(c, idNumber, z.uuid(), "DATA_EDITED", "Diedit oleh " + staff.name() + ": [" + snap(z) + "] -> [" + snap(after) + "]", staff.uuid());
            log(c, staff, "CITIZEN_EDIT", z.uuid(), idNumber, "[" + snap(z) + "] -> [" + snap(after) + "]");
            notify(c, z.uuid(), "Data KTP-mu diperbarui oleh staff.");
            return after; });
    }
    public Result<Void> revoke(Actor staff, String idNumber, boolean permanent, String reason) {
        return run(c -> { need(c, staff, false);
            String rs = reason == null ? "" : reason.trim();
            if (permanent && rs.isEmpty()) throw new Biz("REASON_REQUIRED", "Alasan wajib diisi untuk pencabutan permanen.");
            if (rs.length() > 200) throw new Biz("REASON_LONG", "Alasan maksimal 200 karakter.");
            Citizen z = Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber).orElseThrow(() -> new Biz("NOT_FOUND", "Warga tidak ditemukan."));
            if (z.status() == Status.PERMA_REVOKED) throw new Biz("ALREADY", "KTP ini sudah dicabut permanen.");
            if (!permanent && z.status() != Status.ACTIVE) throw new Biz("ALREADY", "KTP ini sudah tidak aktif.");
            Db.exec(c, "UPDATE citizens SET status=?, revoked_at=?, revoke_reason=? WHERE id_number=?", permanent ? Status.PERMA_REVOKED : Status.REVOKED, now(), rs, idNumber);
            Db.exec(c, "UPDATE name_changes SET status='CANCELLED', decided_at=? WHERE id_number=? AND status='PENDING'", now(), idNumber);
            if (permanent) Db.exec(c, "INSERT OR IGNORE INTO blocks(uuid,id_number,reason,created_by,created_at) VALUES(?,?,?,?,?)", z.uuid(), idNumber, rs, staff.uuid(), now());
            hist(c, idNumber, z.uuid(), permanent ? "REVOKED_PERMANENT" : "REVOKED", (permanent ? "Dicabut permanen" : "Dicabut") + " oleh " + staff.name() + (rs.isEmpty() ? "" : ": " + rs), staff.uuid());
            log(c, staff, permanent ? "REVOKE_PERMANENT" : "REVOKE", z.uuid(), idNumber, rs);
            notify(c, z.uuid(), permanent ? "KTP-mu dicabut PERMANEN. Alasan: " + rs + ". Kamu dapat mengajukan banding melalui menu /ki." : "KTP-mu telah dicabut" + (rs.isEmpty() ? "." : ". Alasan: " + rs) + " Kamu dapat mengajukan KTP kembali.");
            return null; });
    }

    // ---------- name change ----------
    public long nameChangeCooldownRemainingMs(UUID uuid) {
        return readOr(c -> {
            Optional<Long> last = Db.one(c, "SELECT MAX(n.decided_at) FROM name_changes n JOIN citizens z ON z.id_number=n.id_number WHERE z.uuid=? AND n.status='APPROVED' AND z.status='ACTIVE'", r -> { long v = r.getLong(1); return r.wasNull() ? 0L : v; }, uuid);
            long lastAt = last.orElse(0L); if (lastAt == 0) return 0L;
            return Math.max(0, lastAt + cfg.nameChangeCooldownDays() * 86_400_000L - now()); }, 0L);
    }
    public Result<NameChange> requestNameChange(UUID uuid, String raw) {
        return run(c -> {
            Citizen z = Db.one(c, "SELECT * FROM citizens WHERE uuid=? AND status='ACTIVE'", IdentityService::citizen, uuid).orElseThrow(() -> new Biz("NO_CITIZEN", "Kamu belum memiliki KTP aktif."));
            if (Db.one(c, "SELECT 1 FROM name_changes WHERE id_number=? AND status='PENDING'", r -> 1, z.idNumber()).isPresent()) throw new Biz("PENDING_EXISTS", "Kamu masih memiliki pengajuan perubahan nama yang menunggu.");
            long rem = nameChangeCooldownRemainingMs(uuid);
            if (rem > 0) throw new Biz("COOLDOWN", "Perubahan nama dapat diajukan lagi dalam " + fmtDuration(rem) + ".");
            String n = NameRules.validate(raw); String k = NameRules.key(n);
            if (k.equals(z.name().toLowerCase(Locale.ROOT))) throw new Biz("SAME_NAME", "Nama baru sama dengan nama saat ini.");
            if (nameTaken(c, k, null, z.idNumber())) throw new Biz("NAME_TAKEN", "Nama \"" + n + "\" sudah digunakan atau pernah diterbitkan.");
            long id = Db.insertId(c, "INSERT INTO name_changes(id_number,old_name,new_name,new_key,status,requested_at) VALUES(?,?,?,?,'PENDING',?)", z.idNumber(), z.name(), n, k, now());
            hist(c, z.idNumber(), uuid, "NAME_CHANGE_REQUESTED", z.name() + " -> " + n, uuid);
            log(c, new Actor(uuid, "(warga)", Role.NONE), "NAME_CHANGE_REQUEST", uuid, z.idNumber(), z.name() + " -> " + n);
            return Db.one(c, "SELECT * FROM name_changes WHERE id=?", IdentityService::nc, id).orElseThrow(); });
    }
    public Result<Citizen> approveNameChange(Actor staff, int id) {
        return run(c -> { need(c, staff, false);
            NameChange n = Db.one(c, "SELECT * FROM name_changes WHERE id=?", IdentityService::nc, id).orElseThrow(() -> new Biz("NOT_FOUND", "Pengajuan tidak ditemukan."));
            if (!n.status().equals("PENDING")) throw new Biz("NOT_PENDING", "Pengajuan ini sudah diputuskan.");
            Citizen z = Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, n.idNumber()).orElseThrow();
            if (z.status() != Status.ACTIVE) throw new Biz("NOT_ACTIVE", "KTP pemohon sudah tidak aktif.");
            String k = NameRules.key(n.newName());
            if (Db.one(c, "SELECT 1 FROM used_names WHERE name_key=?", r -> 1, k).isPresent()) throw new Biz("NAME_TAKEN", "Nama baru sudah digunakan oleh KTP lain.");
            Db.exec(c, "INSERT INTO used_names(name_key,name,id_number,used_at) VALUES(?,?,?,?)", k, n.newName(), z.idNumber(), now());
            Db.exec(c, "UPDATE citizens SET name=?, name_key=? WHERE id_number=?", n.newName(), k, z.idNumber());
            Db.exec(c, "UPDATE name_changes SET status='APPROVED', decided_at=?, decided_by=? WHERE id=?", now(), staff.uuid(), id);
            hist(c, z.idNumber(), z.uuid(), "NAME_CHANGE_APPROVED", n.oldName() + " -> " + n.newName() + " (oleh " + staff.name() + ")", staff.uuid());
            log(c, staff, "NAME_CHANGE_APPROVE", z.uuid(), z.idNumber(), n.oldName() + " -> " + n.newName());
            notify(c, z.uuid(), "Perubahan namamu disetujui. Nama baru: " + n.newName());
            return Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, z.idNumber()).orElseThrow(); });
    }
    public Result<Void> rejectNameChange(Actor staff, int id, String reason) {
        return run(c -> { need(c, staff, false);
            String rs = reason == null ? "" : reason.trim();
            if (rs.isEmpty()) throw new Biz("REASON_REQUIRED", "Alasan penolakan wajib diisi.");
            if (rs.length() > 200) throw new Biz("REASON_LONG", "Alasan maksimal 200 karakter.");
            NameChange n = Db.one(c, "SELECT * FROM name_changes WHERE id=?", IdentityService::nc, id).orElseThrow(() -> new Biz("NOT_FOUND", "Pengajuan tidak ditemukan."));
            if (!n.status().equals("PENDING")) throw new Biz("NOT_PENDING", "Pengajuan ini sudah diputuskan.");
            UUID owner = Db.one(c, "SELECT uuid FROM citizens WHERE id_number=?", r -> u(r.getString(1)), n.idNumber()).orElseThrow();
            Db.exec(c, "UPDATE name_changes SET status='REJECTED', decided_at=?, decided_by=?, reject_reason=? WHERE id=?", now(), staff.uuid(), rs, id);
            hist(c, n.idNumber(), owner, "NAME_CHANGE_REJECTED", n.oldName() + " -> " + n.newName() + " ditolak: " + rs, staff.uuid());
            log(c, staff, "NAME_CHANGE_REJECT", owner, n.idNumber(), rs);
            notify(c, owner, "Perubahan namamu ditolak. Alasan: " + rs + ". Kamu boleh mengajukan ulang."); return null; });
    }
    public Optional<NameChange> pendingNameChangeOf(UUID uuid) {
        return readOr(c -> Db.one(c, "SELECT n.* FROM name_changes n JOIN citizens z ON z.id_number=n.id_number WHERE z.uuid=? AND n.status='PENDING'", IdentityService::nc, uuid), Optional.empty());
    }
    public Optional<NameChange> nameChange(int id) { return readOr(c -> Db.one(c, "SELECT * FROM name_changes WHERE id=?", IdentityService::nc, id), Optional.empty()); }
    public List<NameChange> pendingNameChanges(int offset, int limit) { return readOr(c -> Db.list(c, "SELECT * FROM name_changes WHERE status='PENDING' ORDER BY id LIMIT ? OFFSET ?", IdentityService::nc, limit, offset), List.of()); }
    public int countPendingNameChanges() { return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM name_changes WHERE status='PENDING'", r -> r.getInt(1)).orElse(0), 0); }
    public List<NameChange> nameChangesOf(String idNumber) { return readOr(c -> Db.list(c, "SELECT * FROM name_changes WHERE id_number=? ORDER BY id DESC", IdentityService::nc, idNumber), List.of()); }

    // ---------- appeals ----------
    public Result<Appeal> fileAppeal(UUID uuid, String text) {
        return run(c -> {
            Block b = Db.one(c, "SELECT * FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> new Block(r.getInt("id"), u(r.getString("uuid")), r.getString("id_number"), r.getString("reason"), u(r.getString("created_by")), r.getLong("created_at")), uuid)
                    .orElseThrow(() -> new Biz("NOT_BLOCKED", "Banding hanya untuk warga yang mendapat pencabutan permanen."));
            String t = text == null ? "" : text.trim();
            if (t.isEmpty()) throw new Biz("TEXT_REQUIRED", "Isi banding tidak boleh kosong.");
            if (t.length() > 300) throw new Biz("TEXT_LONG", "Isi banding maksimal 300 karakter.");
            if (Db.one(c, "SELECT 1 FROM appeals WHERE uuid=? AND status='PENDING'", r -> 1, uuid).isPresent()) throw new Biz("PENDING_EXISTS", "Kamu masih memiliki banding yang menunggu keputusan.");
            Optional<Long> lastRej = Db.one(c, "SELECT MAX(decided_at) FROM appeals WHERE uuid=? AND status='REJECTED'", r -> { long v = r.getLong(1); return r.wasNull() ? 0L : v; }, uuid);
            long cd = lastRej.orElse(0L) == 0 ? 0 : lastRej.get() + cfg.appealCooldownDays() * 86_400_000L - now();
            if (cd > 0) throw new Biz("COOLDOWN", "Banding baru dapat diajukan dalam " + fmtDuration(cd) + ".");
            long id = Db.insertId(c, "INSERT INTO appeals(uuid,id_number,text,status,created_at) VALUES(?,?,?,'PENDING',?)", uuid, b.idNumber(), t, now());
            hist(c, b.idNumber(), uuid, "APPEAL_FILED", t, uuid);
            log(c, new Actor(uuid, "(warga)", Role.NONE), "APPEAL_FILE", uuid, b.idNumber(), t);
            return Db.one(c, "SELECT * FROM appeals WHERE id=?", IdentityService::appeal, id).orElseThrow(); });
    }
    public Result<Void> decideAppeal(Actor admin, int id, boolean accept, String note) {
        return run(c -> { need(c, admin, true);
            Appeal a = Db.one(c, "SELECT * FROM appeals WHERE id=?", IdentityService::appeal, id).orElseThrow(() -> new Biz("NOT_FOUND", "Banding tidak ditemukan."));
            if (!a.status().equals("PENDING")) throw new Biz("NOT_PENDING", "Banding ini sudah diputuskan.");
            String nt = note == null ? "" : note.trim(); if (nt.length() > 200) throw new Biz("REASON_LONG", "Catatan maksimal 200 karakter.");
            Db.exec(c, "UPDATE appeals SET status=?, decided_at=?, decided_by=?, note=? WHERE id=?", accept ? "ACCEPTED" : "REJECTED", now(), admin.uuid(), nt, id);
            if (accept) Db.exec(c, "UPDATE blocks SET lifted_at=?, lifted_by=? WHERE uuid=? AND lifted_at IS NULL", now(), admin.uuid(), a.uuid());
            hist(c, a.idNumber(), a.uuid(), accept ? "APPEAL_ACCEPTED" : "APPEAL_REJECTED", (accept ? "Banding diterima" : "Banding ditolak") + " oleh " + admin.name() + (nt.isEmpty() ? "" : ": " + nt), admin.uuid());
            log(c, admin, accept ? "APPEAL_ACCEPT" : "APPEAL_REJECT", a.uuid(), a.idNumber(), nt);
            notify(c, a.uuid(), accept ? "Bandingmu DITERIMA. Blokir dicabut; kamu dapat mengajukan KTP kembali." : "Bandingmu ditolak." + (nt.isEmpty() ? "" : " Catatan: " + nt));
            return null; });
    }
    public Optional<Appeal> appeal(int id) { return readOr(c -> Db.one(c, "SELECT * FROM appeals WHERE id=?", IdentityService::appeal, id), Optional.empty()); }
    public List<Appeal> pendingAppeals(int offset, int limit) { return readOr(c -> Db.list(c, "SELECT * FROM appeals WHERE status='PENDING' ORDER BY id LIMIT ? OFFSET ?", IdentityService::appeal, limit, offset), List.of()); }
    public int countPendingAppeals() { return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM appeals WHERE status='PENDING'", r -> r.getInt(1)).orElse(0), 0); }
    public Optional<Appeal> pendingAppealOf(UUID uuid) { return readOr(c -> Db.one(c, "SELECT * FROM appeals WHERE uuid=? AND status='PENDING'", IdentityService::appeal, uuid), Optional.empty()); }

    // ---------- UUID move ----------
    public Result<Citizen> moveUuid(Actor admin, String idNumber, UUID expectedOld, UUID newUuid, boolean newUuidKnown) {
        return run(c -> { need(c, admin, true);
            Citizen z = Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber).orElseThrow(() -> new Biz("NOT_FOUND", "Warga tidak ditemukan."));
            if (z.status() != Status.ACTIVE) throw new Biz("NOT_ACTIVE", "Hanya KTP aktif yang dapat dipindahkan.");
            if (newUuid == null || newUuid.equals(new UUID(0, 0))) throw new Biz("BAD_UUID", "UUID baru tidak valid.");
            if (!z.uuid().equals(expectedOld)) throw new Biz("OLD_MISMATCH", "UUID lama tidak cocok dengan data saat ini (data berubah). Muat ulang.");
            if (z.uuid().equals(newUuid)) throw new Biz("SAME_UUID", "UUID baru sama dengan UUID lama.");
            if (!newUuidKnown) throw new Biz("UNVERIFIED", "UUID baru belum terverifikasi (pemain belum pernah masuk server).");
            if (Db.one(c, "SELECT 1 FROM citizens WHERE uuid=? AND status='ACTIVE'", r -> 1, newUuid).isPresent()) throw new Biz("TARGET_HAS_ID", "UUID baru sudah memiliki KTP aktif.");
            if (Db.one(c, "SELECT 1 FROM blocks WHERE uuid=? AND lifted_at IS NULL", r -> 1, newUuid).isPresent()) throw new Biz("BLOCKED", "UUID baru sedang diblokir.");
            Db.exec(c, "UPDATE citizens SET uuid=? WHERE id_number=?", newUuid, idNumber);
            String ver = "lama=cocok; baru=dikenal server; tanpa KTP aktif; tidak diblokir";
            Db.exec(c, "INSERT INTO uuid_moves(id_number,old_uuid,new_uuid,admin,at,verification) VALUES(?,?,?,?,?,?)", idNumber, z.uuid(), newUuid, admin.uuid(), now(), ver);
            hist(c, idNumber, newUuid, "UUID_MOVED", z.uuid() + " -> " + newUuid, admin.uuid());
            log(c, admin, "UUID_MOVE", newUuid, idNumber, "old=" + z.uuid() + " new=" + newUuid + " admin=" + admin.uuid() + " verifikasi: " + ver);
            notify(c, newUuid, "KTP " + idNumber + " dipindahkan ke akunmu.");
            return Db.one(c, "SELECT * FROM citizens WHERE id_number=?", IdentityService::citizen, idNumber).orElseThrow(); });
    }

    // ---------- history / audit ----------
    /** Staff: history of any citizen. */
    public Result<List<HistoryEntry>> historyOf(Actor staff, String idNumber, int offset, int limit) {
        return read(c -> { need(c, staff, false);
            return Db.list(c, "SELECT * FROM history WHERE id_number=? OR uuid IN (SELECT uuid FROM citizens WHERE id_number=?) ORDER BY id DESC LIMIT ? OFFSET ?", IdentityService::hist, idNumber, idNumber, limit, offset); });
    }
    /** Citizen: only own history (by current UUID or by id numbers ever held by this UUID). */
    public List<HistoryEntry> ownHistory(UUID uuid, int offset, int limit) {
        return readOr(c -> Db.list(c, "SELECT * FROM history WHERE uuid=? OR id_number IN (SELECT id_number FROM citizens WHERE uuid=?) ORDER BY id DESC LIMIT ? OFFSET ?", IdentityService::hist, uuid, uuid, limit, offset), List.of());
    }
    public int countOwnHistory(UUID uuid) { return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM history WHERE uuid=? OR id_number IN (SELECT id_number FROM citizens WHERE uuid=?)", r -> r.getInt(1), uuid, uuid).orElse(0), 0); }
    public int countHistoryOf(String idNumber) { return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM history WHERE id_number=? OR uuid IN (SELECT uuid FROM citizens WHERE id_number=?)", r -> r.getInt(1), idNumber, idNumber).orElse(0), 0); }
    public Result<List<AuditEntry>> auditLog(Actor staff, int offset, int limit) {
        return read(c -> { need(c, staff, false); return Db.list(c, "SELECT * FROM audit_log ORDER BY id DESC LIMIT ? OFFSET ?", IdentityService::audit, limit, offset); });
    }
    public int countAudit() { return readOr(c -> Db.one(c, "SELECT COUNT(*) FROM audit_log", r -> r.getInt(1)).orElse(0), 0); }
    public void auditExternal(Actor actor, String action, UUID target, String idNumber, String detail) { run(c -> { log(c, actor, action, target, idNumber, detail); return null; }); }
    public void historyExternal(String idNumber, UUID uuid, String type, String detail, UUID actor) { run(c -> { hist(c, idNumber, uuid, type, detail, actor); return null; }); }

    public static String fmtDuration(long ms) {
        long s = Math.max(1, ms / 1000), d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        if (d > 0) return d + " hari " + h + " jam"; if (h > 0) return h + " jam " + m + " menit"; if (m > 0) return m + " menit"; return s + " detik";
    }
}
