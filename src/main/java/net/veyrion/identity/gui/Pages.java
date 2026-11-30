package net.veyrion.identity.gui;

import net.veyrion.identity.core.*;
import net.veyrion.identity.core.Models.*;
import net.veyrion.identity.hud.CardData;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Every Veyrion page. All pages share one frame system (see tools/gen_assets.py); logic runs through IdentityService. */
public final class Pages {
    static final String G = "&#b8892b", T = "&#f1e9d2", M = "&#c8b070", R = "&#c0603a", OK = "&#8fbf5a";
    static final int BACK = 45, SEARCH = 46, PREV = 48, INFO = 49, NEXT = 50, CLOSE = 53, PAGE = 45;
    private final IdentityService svc;
    public Pages(IdentityService svc) { this.svc = svc; }

    private static List<String> lore(String... l) { return new ArrayList<>(Arrays.asList(l)); }
    private static String h(String s) { return "&l" + G + s; }
    private static String roleLabel(Role r) { return r == Role.ADMIN ? "Admin" : r == Role.TRUSTED ? "Trusted Staff" : "Warga"; }
    private static String statusLabel(Status s) { return switch (s) { case ACTIVE -> OK + "AKTIF"; case REVOKED -> R + "DICABUT"; case PERMA_REVOKED -> R + "DICABUT PERMANEN"; }; }
    private static int pages(int total) { return Math.max(1, (total + PAGE - 1) / PAGE); }

    private void nav(Page p, GuiContext ctx, boolean back, int page, int total, Supplier<Page> prev, Supplier<Page> next) {
        if (back) p.set(BACK, new Btn("btn_back", h("Kembali"), lore(M + "Ke halaman sebelumnya"), GuiContext::back));
        if (page > 0) p.set(PREV, new Btn("btn_prev", h("Sebelumnya"), lore(), c -> c.replace(prev)));
        p.set(INFO, new Btn("btn_info", h("Halaman " + (page + 1) + "/" + pages(total)), lore(M + "Total: " + total), c -> {}));
        if ((page + 1) * PAGE < total) p.set(NEXT, new Btn("btn_next", h("Berikutnya"), lore(), c -> c.replace(next)));
        p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
    }
    private Page denied(GuiContext ctx) { ctx.error("Kamu tidak memiliki izin untuk membuka halaman ini."); return citizenMenu(ctx); }
    private boolean staff(GuiContext ctx) { return ctx.actor().staff(); }
    private <T> void handle(GuiContext ctx, Result<T> r, String okMsg, Runnable after) {
        if (r.ok()) { if (okMsg != null) ctx.say(okMsg); } else ctx.error(r.message());
        if (after != null) after.run();
    }

    // ---------------- main administration ----------------
    public Page mainAdmin(GuiContext ctx) {
        if (!staff(ctx)) return denied(ctx);
        Actor a = ctx.actor(); Page p = new Page("main_admin", 6);
        int pend = svc.countPending(), nc = svc.countPendingNameChanges(), ap = svc.countPendingAppeals();
        p.set(10, new Btn("btn_pending", h("Pengajuan KTP"), lore(M + "Menunggu keputusan: " + T + pend, "", G + "Klik untuk membuka"), c -> c.open(() -> applications(c, 0))));
        p.set(12, new Btn("btn_list", h("Daftar Warga"), lore(M + "Seluruh KTP terbit", M + "Total: " + T + svc.countCitizens(""), "", G + "Klik untuk membuka"), c -> c.open(() -> residents(c, "", 0))));
        p.set(14, new Btn("btn_search", h("Cari Warga"), lore(M + "Cari berdasarkan nama,", M + "nomor identitas, atau UUID", "", G + "Klik untuk mencari"),
                c -> c.prompt("Cari Warga", "", t -> c.open(() -> residents(c, t, 0)))));
        p.set(16, new Btn("btn_name", h("Perubahan Nama"), lore(M + "Menunggu keputusan: " + T + nc, "", G + "Klik untuk membuka"), c -> c.open(() -> nameRequests(c, 0))));
        p.set(28, new Btn("btn_appeal", h("Banding"), lore(M + "Menunggu keputusan: " + T + ap, a.admin() ? "" : R + "Hanya admin yang memutuskan", G + "Klik untuk membuka"), c -> c.open(() -> appeals(c, 0))));
        p.set(30, new Btn("btn_audit", h("Audit Log"), lore(M + "Entri: " + T + svc.countAudit(), "", G + "Klik untuk membuka"), c -> c.open(() -> audit(c, 0))));
        p.set(32, new Btn("btn_person", h("Menu Warga"), lore(M + "Layanan kewargaan pribadi", "", G + "Klik untuk membuka"), c -> c.open(() -> citizenMenu(c))));
        p.set(34, new Btn("btn_info", h("Peran: " + roleLabel(a.role())), lore(M + "Akses dicek ulang di server", M + "pada setiap tindakan"), c -> {}));
        p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    // ---------------- citizen menu ----------------
    public Page citizenMenu(GuiContext ctx) {
        UUID me = ctx.viewer(); Page p = new Page("citizen_menu", 6);
        Optional<Citizen> cz = svc.activeCitizen(me); Optional<Invite> inv = svc.invite(me); Optional<Application> pend = svc.pendingApplication(me);
        boolean blocked = svc.isBlocked(me);
        List<String> fl = lore();
        if (pend.isPresent()) { fl.add(M + "Pengajuan sedang menunggu keputusan staff."); fl.add(M + "Kedaluwarsa: " + T + Fmt.time(pend.get().expiresAt())); }
        else if (cz.isPresent()) fl.add(M + "Kamu sudah memiliki KTP aktif.");
        else if (blocked) fl.add(R + "Kamu diblokir dari pengajuan KTP.");
        else if (inv.isPresent()) { fl.add(OK + "Staff telah memulai pendaftaranmu."); fl.add(M + "Isi sebelum: " + T + Fmt.time(inv.get().expiresAt())); fl.add(""); fl.add(G + "Klik untuk mengisi formulir"); }
        else fl.add(M + "Minta staff memulai pendaftaran (/ki daftar).");
        p.set(11, new Btn("btn_pending", h("Ajukan KTP"), fl, c -> {
            if (svc.invite(c.viewer()).isEmpty()) { c.error("Tidak ada pendaftaran aktif untukmu. Minta staff memulai pendaftaran."); return; }
            c.open(() -> registerForm(c, new RegDraft())); }));
        p.set(13, new Btn("btn_card", h("KTP Saya"), cz.isPresent() ? lore(M + "No: " + T + cz.get().idNumber(), "", G + "Klik untuk menampilkan", M + "(Sneak untuk menutup)") : lore(R + "Kamu belum memiliki KTP aktif"),
                c -> svc.activeCitizen(c.viewer()).ifPresentOrElse(z -> c.showCard(CardData.of(z)), () -> c.error("Kamu belum memiliki KTP aktif."))));
        List<String> nl = lore();
        long cd = svc.nameChangeCooldownRemainingMs(me); Optional<NameChange> pnc = svc.pendingNameChangeOf(me);
        if (cz.isEmpty()) nl.add(R + "Butuh KTP aktif"); else if (pnc.isPresent()) { nl.add(M + "Menunggu keputusan:"); nl.add(T + pnc.get().newName()); }
        else if (cd > 0) { nl.add(R + "Cooldown: " + IdentityService.fmtDuration(cd)); } else { nl.add(M + "Tidak perlu alasan."); nl.add(""); nl.add(G + "Klik untuk mengajukan"); }
        p.set(15, new Btn("btn_name", h("Ganti Nama Karakter"), nl, c -> c.prompt("Nama Baru", "", t -> handle(c, svc.requestNameChange(c.viewer(), t), "Pengajuan perubahan nama dikirim ke staff.", null))));
        p.set(29, new Btn("btn_history", h("Riwayat Identitas"), lore(M + "Seluruh catatan identitasmu", "", G + "Klik untuk membuka"), c -> c.open(() -> history(c, null, 0))));
        List<String> al = lore();
        if (!blocked) al.add(M + "Hanya untuk pencabutan permanen"); else { Optional<Appeal> pa = svc.pendingAppealOf(me);
            if (pa.isPresent()) al.add(M + "Banding sedang diproses."); else { al.add(M + "Alasan: " + T + svc.activeBlock(me).map(Block::reason).orElse("-")); al.add(""); al.add(G + "Klik untuk mengajukan banding"); } }
        p.set(31, new Btn("btn_appeal", h("Ajukan Banding"), al, c -> { if (!svc.isBlocked(c.viewer())) { c.error("Banding hanya untuk pencabutan permanen."); return; }
            c.prompt("Isi Banding", "", t -> handle(c, svc.fileAppeal(c.viewer(), t), "Banding diajukan. Admin akan memutuskan.", null)); }));
        List<String> st = lore(M + "Nama Minecraft: " + T + ctx.viewerName());
        cz.ifPresent(z -> { st.add(M + "Karakter: " + T + z.name()); st.add(M + "Status: " + statusLabel(z.status())); });
        p.set(33, new Btn("btn_info", h("Status Kewargaan"), st, c -> {}));
        if (staff(ctx)) p.set(BACK, new Btn("btn_back", h("Menu Administrasi"), lore(), c -> c.replace(() -> mainAdmin(c))));
        p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    // ---------------- registration form ----------------
    public static final class RegDraft { String name; String birth; Race race; }
    public Page registerForm(GuiContext ctx, RegDraft d) {
        Page p = new Page("register_form", 6);
        List<String> nl = lore(M + "Nilai: " + T + (d.name == null ? "(kosong)" : d.name), M + "Minimal 2 kata, maks 32 karakter", "", G + "Klik untuk mengisi");
        p.set(20, new Btn("btn_name", h("Nama Karakter"), nl, c -> c.prompt("Nama Karakter", d.name == null ? "" : d.name, t -> { Result<String> r = svc.checkName(t, c.viewer(), null);
            if (r.ok()) { d.name = r.value(); c.say("Nama diterima: " + r.value()); } else c.error(r.message()); c.replace(() -> registerForm(c, d)); })));
        String age = "-"; try { if (d.birth != null) age = AgeCalc.age(AgeCalc.parse(d.birth, svc.today()), svc.today()) + " tahun"; } catch (Biz ignored) {}
        p.set(22, new Btn("btn_history", h("Tanggal Lahir"), lore(M + "Nilai: " + T + (d.birth == null ? "(kosong)" : d.birth), M + "Umur otomatis: " + T + age, M + "Format DD-MM-YYYY", "", G + "Klik untuk mengisi"),
                c -> c.prompt("Tanggal Lahir DD-MM-YYYY", d.birth == null ? "" : d.birth, t -> { try { AgeCalc.parse(t, svc.today()); d.birth = t.trim(); c.say("Tanggal lahir diterima."); } catch (Biz e) { c.error(e.getMessage()); } c.replace(() -> registerForm(c, d)); })));
        p.set(24, new Btn(d.race == null ? "btn_person" : "race_" + d.race.name().toLowerCase(Locale.ROOT), h("Ras"), lore(M + "Nilai: " + T + (d.race == null ? "(belum dipilih)" : d.race.label), "", G + "Klik untuk memilih"), c -> c.open(() -> raceSelect(c, d))));
        boolean ready = d.name != null && d.birth != null && d.race != null;
        p.set(31, new Btn("btn_eye", h("Pratinjau KTP"), lore(ready ? G + "Klik untuk melihat pratinjau" : R + "Lengkapi seluruh data dahulu", M + "(Sneak untuk menutup)"), c -> {
            if (!ready) { c.error("Lengkapi seluruh data dahulu."); return; }
            try { c.showCard(CardData.preview(c.viewer(), d.name, AgeCalc.parse(d.birth, svc.today()), d.race)); } catch (Biz e) { c.error(e.getMessage()); } }));
        p.set(40, new Btn("btn_save", h("Kirim Pengajuan"), lore(ready ? G + "Klik untuk mengirim ke staff" : R + "Lengkapi seluruh data dahulu"), c -> {
            if (!ready) { c.error("Lengkapi seluruh data dahulu."); return; }
            Result<Application> r = svc.submitApplication(c.viewer(), d.name, d.birth, d.race);
            if (r.ok()) { c.say("Pengajuan KTP terkirim. Menunggu persetujuan staff."); c.back(); } else c.error(r.message()); }));
        p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }
    public Page raceSelect(GuiContext ctx, RegDraft d) { return raceSelect(ctx, r -> d.race = r, () -> d.race); }
    private Page raceSelect(GuiContext ctx, Consumer<Race> set, Supplier<Race> cur) {
        Page p = new Page("race_select", 3); int[] slots = {10, 12, 14, 16}; int i = 0;
        for (Race r : Race.values()) p.set(slots[i++], new Btn("race_" + r.name().toLowerCase(Locale.ROOT), h(r.label), lore(cur.get() == r ? OK + "Dipilih" : G + "Klik untuk memilih"), c -> { set.accept(r); c.back(); }));
        p.set(18, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(26, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    // ---------------- applications ----------------
    private static List<String> appLore(Application a, LocalDateSupplier today) {
        return lore(M + "Pemohon: " + T + a.uuid().toString().substring(0, 8), M + "Nama: " + T + a.name(), M + "Lahir: " + T + AgeCalc.format(a.birth()) + " (" + AgeCalc.age(a.birth(), today.get()) + " th)", M + "Ras: " + T + a.race().label, M + "Diajukan: " + T + Fmt.time(a.createdAt()), M + "Kedaluwarsa: " + T + Fmt.time(a.expiresAt()));
    }
    interface LocalDateSupplier extends Supplier<java.time.LocalDate> {}
    public Page applications(GuiContext ctx, int page) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("applications", 6);
        int total = svc.countPending(); LocalDateSupplier td = svc::today; int slot = 0;
        for (Application a : svc.pendingApplications(page * PAGE, PAGE)) { List<String> l = appLore(a, td); l.add(""); l.add(G + "Klik untuk membuka detail"); int id = a.id();
            p.set(slot++, new Btn("btn_pending", h("#" + a.id() + " " + a.name()), l, c -> c.open(() -> applicationDetail(c, id)))); }
        nav(p, ctx, true, page, total, () -> applications(ctx, page - 1), () -> applications(ctx, page + 1));
        return p;
    }
    public Page applicationDetail(GuiContext ctx, int id) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("application_detail", 6);
        Optional<Application> oa = svc.application(id);
        if (oa.isEmpty() || !oa.get().status().equals("PENDING")) { ctx.error("Pengajuan tidak lagi menunggu."); p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(22, new Btn("btn_info", h("Pengajuan tidak tersedia"), lore(M + "Status: " + oa.map(Application::status).orElse("hilang")), c -> {})); return p; }
        Application a = oa.get(); List<String> l = appLore(a, svc::today); l.add(M + "UUID: " + T + a.uuid());
        p.set(13, new Btn("btn_person", h("Detail Pemohon"), l, a.uuid(), c -> {}));
        p.set(20, new Btn("btn_eye", h("Pratinjau KTP"), lore(G + "Klik untuk melihat", M + "(Sneak untuk menutup)"), c -> c.showCard(CardData.preview(a.uuid(), a.name(), a.birth(), a.race()))));
        p.set(29, new Btn("btn_accept", h("TERIMA"), lore(M + "Menerbitkan KTP dan nomor identitas", "", G + "Klik untuk menerima"), c -> {
            Result<Citizen> r = svc.approve(c.actor(), id); if (r.ok()) c.say("KTP " + r.value().idNumber() + " diterbitkan untuk " + r.value().name() + "."); else c.error(r.message()); c.back(); }));
        p.set(33, new Btn("btn_reject", h("TOLAK"), lore(M + "Alasan wajib diisi", "", G + "Klik untuk menolak"), c ->
            c.prompt("Alasan Penolakan", "", t -> { Result<Void> r = svc.reject(c.actor(), id, t); if (r.ok()) { c.say("Pengajuan ditolak."); c.back(); } else c.error(r.message()); })));
        p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    // ---------------- residents ----------------
    private static List<String> citizenLore(Citizen z, java.time.LocalDate today) {
        return lore(M + "No: " + T + z.idNumber(), M + "Lahir: " + T + AgeCalc.format(z.birth()) + " (" + AgeCalc.age(z.birth(), today) + " th)", M + "Ras: " + T + z.race().label, M + "Status: " + statusLabel(z.status()), M + "Terbit: " + T + Fmt.time(z.issuedAt()));
    }
    public Page residents(GuiContext ctx, String query, int page) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("residents", 6);
        int total = svc.countCitizens(query); int slot = 0;
        for (Citizen z : svc.citizens(query, page * PAGE, PAGE)) { List<String> l = citizenLore(z, svc.today()); l.add(""); l.add(G + "Klik untuk membuka detail"); String id = z.idNumber();
            p.set(slot++, new Btn("head", h(z.name()), l, z.uuid(), c -> c.open(() -> citizenDetail(c, id)))); }
        nav(p, ctx, true, page, total, () -> residents(ctx, query, page - 1), () -> residents(ctx, query, page + 1));
        p.set(SEARCH, new Btn("btn_search", h("Cari"), lore(M + "Filter: " + T + (query == null || query.isBlank() ? "(semua)" : query)), c -> c.prompt("Cari Warga", query == null ? "" : query, t -> c.replace(() -> residents(c, t, 0)))));
        return p;
    }
    public Page citizenDetail(GuiContext ctx, String idNumber) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("citizen_detail", 6);
        Optional<Citizen> oz = svc.citizen(idNumber);
        if (oz.isEmpty()) { ctx.error("Warga tidak ditemukan."); p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); return p; }
        Citizen z = oz.get(); Actor a = ctx.actor(); List<String> l = citizenLore(z, svc.today()); l.add(M + "UUID: " + T + z.uuid()); if (z.revokedAt() > 0) { l.add(M + "Dicabut: " + T + Fmt.time(z.revokedAt())); if (z.revokeReason() != null && !z.revokeReason().isEmpty()) l.add(M + "Alasan: " + T + z.revokeReason()); }
        p.set(13, new Btn("head", h(z.name()), l, z.uuid(), c -> {}));
        p.set(20, new Btn("btn_eye", h("Pratinjau KTP"), lore(G + "Klik untuk melihat", M + "(Sneak untuk menutup)"), c -> c.showCard(CardData.of(z))));
        p.set(22, new Btn("btn_edit", h("Edit Data"), z.status() == Status.ACTIVE ? lore(M + "Nama, tanggal lahir, ras", M + "Berlaku langsung saat disimpan", "", G + "Klik untuk mengedit") : lore(R + "Hanya KTP aktif"), c -> {
            if (z.status() != Status.ACTIVE) { c.error("Hanya KTP aktif yang dapat diedit."); return; } c.open(() -> editIdentity(c, idNumber, new EditDraft(z)));}));
        p.set(24, new Btn("btn_history", h("Riwayat Identitas"), lore(G + "Klik untuk membuka"), c -> c.open(() -> history(c, idNumber, 0))));
        p.set(29, new Btn("btn_revoke", h("Cabut KTP"), z.status() == Status.ACTIVE ? lore(M + "KTP nonaktif, warga dapat", M + "mengajukan KTP kembali", "", G + "Klik untuk mencabut") : lore(R + "KTP sudah tidak aktif"), c -> {
            if (z.status() != Status.ACTIVE) { c.error("KTP sudah tidak aktif."); return; }
            c.prompt("Alasan (boleh kosong)", "-", t -> { String reason = t == null || t.trim().equals("-") ? "" : t.trim();
                c.open(() -> confirm(c, "Cabut KTP " + idNumber + "?", lore(M + "Warga: " + T + z.name(), M + "Alasan: " + T + (reason.isEmpty() ? "-" : reason)), cc -> { handle(cc, svc.revoke(cc.actor(), idNumber, false, reason), "KTP dicabut.", null); cc.back(); })); }); }));
        p.set(31, new Btn("btn_perma", h("Cabut PERMANEN"), z.status() != Status.PERMA_REVOKED ? lore(M + "Warga diblokir dari pengajuan baru", M + "Alasan wajib diisi", "", G + "Klik untuk mencabut permanen") : lore(R + "Sudah dicabut permanen"), c -> {
            if (z.status() == Status.PERMA_REVOKED) { c.error("Sudah dicabut permanen."); return; }
            c.prompt("Alasan Pencabutan Permanen", "", t -> { if (t == null || t.trim().isEmpty()) { c.error("Alasan wajib diisi untuk pencabutan permanen."); return; } String reason = t.trim();
                c.open(() -> confirm(c, "Cabut PERMANEN " + idNumber + "?", lore(M + "Warga: " + T + z.name(), M + "Alasan: " + T + reason, R + "Warga diblokir dari KTP baru"), cc -> { handle(cc, svc.revoke(cc.actor(), idNumber, true, reason), "KTP dicabut permanen.", null); cc.back(); })); }); }));
        p.set(33, new Btn("btn_move", h("Pindahkan UUID"), a.admin() && z.status() == Status.ACTIVE ? lore(M + "Hanya admin", M + "Nomor identitas & riwayat tetap", "", G + "Klik untuk memindahkan") : lore(R + (a.admin() ? "Hanya KTP aktif" : "Hanya admin")), c -> {
            if (!c.actor().admin()) { c.error("Hanya admin yang dapat memindahkan UUID."); return; }
            c.prompt("UUID baru / nama pemain", "", t -> { UUID nu = c.resolvePlayer(t); if (nu == null) { c.error("UUID/pemain tidak ditemukan atau tidak valid."); return; } boolean known = c.knownPlayer(nu);
                c.open(() -> confirm(c, "Pindahkan UUID " + idNumber + "?", lore(M + "UUID lama: " + T + z.uuid(), M + "UUID baru: " + T + nu, M + "Terverifikasi: " + (known ? OK + "ya" : R + "TIDAK (pemain belum pernah masuk)")),
                        cc -> { handle(cc, svc.moveUuid(cc.actor(), idNumber, z.uuid(), nu, known), "UUID dipindahkan.", null); cc.back(); })); }); }));
        p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    public static final class EditDraft { String name, birth; Race race; final Citizen orig;
        EditDraft(Citizen z) { orig = z; name = z.name(); birth = AgeCalc.format(z.birth()); race = z.race(); } }
    public Page editIdentity(GuiContext ctx, String idNumber, EditDraft d) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("edit_identity", 6);
        p.set(20, new Btn("btn_name", h("Nama Karakter"), lore(M + "Nilai: " + T + d.name, "", G + "Klik untuk mengubah"), c -> c.prompt("Nama Karakter", d.name, t -> { Result<String> r = svc.checkName(t, null, idNumber);
            if (r.ok() || NameRules.key(NameRules.normalize(t)).equals(d.orig.name().toLowerCase(Locale.ROOT))) d.name = r.ok() ? r.value() : NameRules.normalize(t); else c.error(r.message()); c.replace(() -> editIdentity(c, idNumber, d)); })));
        p.set(22, new Btn("btn_history", h("Tanggal Lahir"), lore(M + "Nilai: " + T + d.birth, "", G + "Klik untuk mengubah"), c -> c.prompt("Tanggal Lahir DD-MM-YYYY", d.birth, t -> { try { AgeCalc.parse(t, svc.today()); d.birth = t.trim(); } catch (Biz e) { c.error(e.getMessage()); } c.replace(() -> editIdentity(c, idNumber, d)); })));
        p.set(24, new Btn("race_" + d.race.name().toLowerCase(Locale.ROOT), h("Ras"), lore(M + "Nilai: " + T + d.race.label, "", G + "Klik untuk mengubah"), c -> c.open(() -> raceSelect(c, r -> d.race = r, () -> d.race))));
        p.set(40, new Btn("btn_save", h("Simpan"), lore(M + "Berlaku langsung tanpa persetujuan ulang", "", G + "Klik untuk menyimpan"), c -> {
            Result<Citizen> r = svc.edit(c.actor(), idNumber, d.name.equals(d.orig.name()) ? null : d.name, d.birth.equals(AgeCalc.format(d.orig.birth())) ? null : d.birth, d.race == d.orig.race() ? null : d.race);
            if (r.ok()) { c.say("Data KTP disimpan."); c.back(); } else c.error(r.message()); }));
        p.set(BACK, new Btn("btn_back", h("Batal"), lore(M + "Buang perubahan"), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        return p;
    }

    // ---------------- name changes ----------------
    public Page nameRequests(GuiContext ctx, int page) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("name_requests", 6); int total = svc.countPendingNameChanges(), slot = 0;
        for (NameChange n : svc.pendingNameChanges(page * PAGE, PAGE)) { int id = n.id();
            p.set(slot++, new Btn("btn_name", h(n.oldName() + " > " + n.newName()), lore(M + "No: " + T + n.idNumber(), M + "Diajukan: " + T + Fmt.time(n.requestedAt()), "", G + "Klik untuk membuka detail"), c -> c.open(() -> nameRequestDetail(c, id)))); }
        nav(p, ctx, true, page, total, () -> nameRequests(ctx, page - 1), () -> nameRequests(ctx, page + 1));
        return p;
    }
    public Page nameRequestDetail(GuiContext ctx, int id) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("name_request_detail", 6); Optional<NameChange> on = svc.nameChange(id);
        p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        if (on.isEmpty() || !on.get().status().equals("PENDING")) { ctx.error("Pengajuan tidak lagi menunggu."); return p; }
        NameChange n = on.get();
        p.set(13, new Btn("btn_name", h("Perubahan Nama"), lore(M + "No: " + T + n.idNumber(), M + "Nama lama: " + T + n.oldName(), M + "Nama baru: " + T + n.newName(), M + "Diajukan: " + T + Fmt.time(n.requestedAt())), c -> {}));
        p.set(29, new Btn("btn_accept", h("TERIMA"), lore(M + "Cooldown 30 hari dihitung dari persetujuan", "", G + "Klik untuk menerima"), c -> { Result<Citizen> r = svc.approveNameChange(c.actor(), id); if (r.ok()) c.say("Nama diubah menjadi " + r.value().name() + "."); else c.error(r.message()); c.back(); }));
        p.set(33, new Btn("btn_reject", h("TOLAK"), lore(M + "Alasan wajib diisi", "", G + "Klik untuk menolak"), c -> c.prompt("Alasan Penolakan", "", t -> { Result<Void> r = svc.rejectNameChange(c.actor(), id, t); if (r.ok()) { c.say("Pengajuan ditolak."); c.back(); } else c.error(r.message()); })));
        return p;
    }

    // ---------------- history (own when idNumber == null) ----------------
    public Page history(GuiContext ctx, String idNumber, int page) {
        Page p = new Page("history", 6); List<HistoryEntry> list; int total;
        if (idNumber == null) { list = svc.ownHistory(ctx.viewer(), page * PAGE, PAGE); total = svc.countOwnHistory(ctx.viewer()); }
        else { if (!staff(ctx)) return denied(ctx); Result<List<HistoryEntry>> r = svc.historyOf(ctx.actor(), idNumber, page * PAGE, PAGE); if (!r.ok()) { ctx.error(r.message()); return citizenMenu(ctx); } list = r.value(); total = svc.countHistoryOf(idNumber); }
        int slot = 0;
        for (HistoryEntry e : list) { List<String> l = lore(M + Fmt.time(e.at())); for (String s : Fmt.wrap(e.detail(), 38)) l.add(T + s); p.set(slot++, new Btn("btn_history", h(Fmt.historyLabel(e.type())), l, c -> {})); }
        nav(p, ctx, true, page, total, () -> history(ctx, idNumber, page - 1), () -> history(ctx, idNumber, page + 1));
        if (list.isEmpty()) p.set(22, new Btn("btn_info", h("Belum ada riwayat"), lore(), c -> {}));
        return p;
    }

    // ---------------- appeals ----------------
    public Page appeals(GuiContext ctx, int page) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("appeals", 6); int total = svc.countPendingAppeals(), slot = 0;
        for (Appeal a : svc.pendingAppeals(page * PAGE, PAGE)) { int id = a.id(); List<String> l = lore(M + "No: " + T + a.idNumber(), M + "Diajukan: " + T + Fmt.time(a.createdAt()), "", G + "Klik untuk membuka detail");
            p.set(slot++, new Btn("btn_appeal", h("Banding #" + a.id()), l, c -> c.open(() -> appealDetail(c, id)))); }
        nav(p, ctx, true, page, total, () -> appeals(ctx, page - 1), () -> appeals(ctx, page + 1));
        return p;
    }
    public Page appealDetail(GuiContext ctx, int id) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("appeal_detail", 6); Optional<Appeal> oa = svc.appeal(id);
        p.set(BACK, new Btn("btn_back", h("Kembali"), lore(), GuiContext::back)); p.set(CLOSE, new Btn("btn_close", h("Tutup"), lore(), GuiContext::close));
        if (oa.isEmpty() || !oa.get().status().equals("PENDING")) { ctx.error("Banding tidak lagi menunggu."); return p; }
        Appeal a = oa.get(); boolean admin = ctx.actor().admin(); List<String> l = lore(M + "No: " + T + a.idNumber(), M + "Diajukan: " + T + Fmt.time(a.createdAt()), M + "Alasan blokir: " + T + svc.activeBlock(a.uuid()).map(Block::reason).orElse("-"), "");
        for (String s : Fmt.wrap(a.text(), 38)) l.add(T + s);
        p.set(13, new Btn("head", h("Isi Banding"), l, a.uuid(), c -> {}));
        p.set(29, new Btn("btn_accept", h("TERIMA BANDING"), admin ? lore(M + "Blokir dicabut; warga dapat", M + "mengajukan KTP kembali", "", G + "Klik untuk menerima") : lore(R + "Hanya admin"), c -> {
            if (!c.actor().admin()) { c.error("Hanya admin yang dapat memutuskan banding."); return; }
            c.open(() -> confirm(c, "Terima banding #" + id + "?", lore(M + "Blokir permanen akan dicabut"), cc -> { handle(cc, svc.decideAppeal(cc.actor(), id, true, ""), "Banding diterima.", null); cc.back(); cc.back(); })); }));
        p.set(33, new Btn("btn_reject", h("TOLAK BANDING"), admin ? lore(M + "Blokir tetap berlaku", "", G + "Klik untuk menolak") : lore(R + "Hanya admin"), c -> {
            if (!c.actor().admin()) { c.error("Hanya admin yang dapat memutuskan banding."); return; }
            c.prompt("Catatan (boleh kosong)", "-", t -> { String note = t == null || t.trim().equals("-") ? "" : t.trim();
                Result<Void> r = svc.decideAppeal(c.actor(), id, false, note); if (r.ok()) { c.say("Banding ditolak."); c.back(); } else c.error(r.message()); }); }));
        return p;
    }

    // ---------------- audit ----------------
    public Page audit(GuiContext ctx, int page) {
        if (!staff(ctx)) return denied(ctx); Page p = new Page("audit", 6);
        Result<List<AuditEntry>> r = svc.auditLog(ctx.actor(), page * PAGE, PAGE); if (!r.ok()) { ctx.error(r.message()); return citizenMenu(ctx); }
        int slot = 0; for (AuditEntry e : r.value()) { List<String> l = lore(M + Fmt.time(e.at()), M + "Oleh: " + T + e.actorName()); if (e.idNumber() != null) l.add(M + "No: " + T + e.idNumber()); for (String s : Fmt.wrap(e.detail(), 38)) l.add(T + s);
            p.set(slot++, new Btn("btn_audit", h(e.action()), l, c -> {})); }
        nav(p, ctx, true, page, svc.countAudit(), () -> audit(ctx, page - 1), () -> audit(ctx, page + 1));
        return p;
    }

    // ---------------- confirmation dialog ----------------
    public Page confirm(GuiContext ctx, String title, List<String> lines, Consumer<GuiContext> yes) {
        Page p = new Page("confirm", 3);
        p.set(11, new Btn("btn_accept", h("KONFIRMASI"), lore(G + "Klik untuk melanjutkan"), yes));
        p.set(13, new Btn("btn_info", h(title), lines, c -> {}));
        p.set(15, new Btn("btn_reject", h("BATAL"), lore(M + "Tidak ada perubahan"), GuiContext::back));
        return p;
    }
}
