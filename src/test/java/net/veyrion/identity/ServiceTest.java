package net.veyrion.identity;
import net.veyrion.identity.core.*;
import net.veyrion.identity.core.Models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ServiceTest {
    @TempDir Path dir; TestClock clock; Db db; IdentityService svc;
    final UUID adminId = UUID.randomUUID(), staffId = UUID.randomUUID();
    Actor admin, staff;
    String url() { return "jdbc:sqlite:" + new File(dir.toFile(), "t.db").getAbsolutePath(); }
    @BeforeEach void up() throws Exception { clock = new TestClock(); db = new Db(url()); svc = new IdentityService(db, clock, Settings.defaults());
        admin = new Actor(adminId, "Admin", Role.ADMIN); assertTrue(svc.trust(admin, staffId, "Staff").ok()); staff = svc.actorFor(staffId, "Staff", false); }
    @AfterEach void down() { db.close(); }

    Citizen issue(String name, String birth, Race race) { UUID u = UUID.randomUUID(); return issue(u, name, birth, race); }
    Citizen issue(UUID u, String name, String birth, Race race) {
        assertTrue(svc.startRegistration(staff, u, "P").ok()); Result<Application> a = svc.submitApplication(u, name, birth, race); assertTrue(a.ok(), a.message());
        Result<Citizen> c = svc.approve(staff, a.value().id()); assertTrue(c.ok(), c.message()); return c.value(); }

    @Test void registrationFlowAndNumbering() {
        UUID u = UUID.randomUUID();
        assertFalse(svc.submitApplication(u, "Leon de Viance", "01-01-2000", Race.ELF).ok(), "needs staff-started registration");
        assertTrue(svc.startRegistration(staff, u, "P").ok());
        Application a = svc.submitApplication(u, "  leon   de Viance ", "01-01-2000", Race.ELF).value();
        assertEquals("leon de Viance", a.name()); assertTrue(svc.activeCitizen(u).isEmpty(), "no card before approval");
        assertFalse(svc.startRegistration(staff, u, "P").ok(), "one pending only");
        Citizen c = svc.approve(staff, a.id()).value(); assertEquals("VYR-000001", c.idNumber()); assertEquals(Status.ACTIVE, c.status());
        assertEquals("VYR-000002", issue("Vian de Viance", "02-02-2001", Race.HUMAN).idNumber());
    }
    @Test void duplicateNamesRejectedGlobally() {
        issue("Leon de Viance", "01-01-2000", Race.ELF);
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P");
        assertEquals("NAME_TAKEN", svc.submitApplication(u, "LEON DE VIANCE", "01-01-2000", Race.ELF).code());
        assertTrue(svc.submitApplication(u, "Leon de Viance II", "01-01-2000", Race.ELF).ok());
    }
    @Test void pendingReservesNameAndExpiresAfter24h() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(); svc.startRegistration(staff, a, "A"); svc.startRegistration(staff, b, "B");
        Application ap = svc.submitApplication(a, "Aria Stonefield", "01-01-2000", Race.HUMAN).value();
        assertEquals("NAME_TAKEN", svc.submitApplication(b, "Aria Stonefield", "01-01-2000", Race.HUMAN).code());
        clock.advanceHours(24); assertEquals(1, svc.expirePending());
        assertEquals("NOT_PENDING", svc.approve(staff, ap.id()).code());
        assertTrue(svc.startRegistration(staff, a, "A").ok(), "staff may restart after expiry");
        assertTrue(svc.startRegistration(staff, b, "B").ok()); assertTrue(svc.submitApplication(b, "Aria Stonefield", "01-01-2000", Race.HUMAN).ok());
    }
    @Test void rejectNeedsReasonAndIsRecorded() {
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P"); int id = svc.submitApplication(u, "Bora Windrider", "01-01-2000", Race.BEAST).value().id();
        assertEquals("REASON_REQUIRED", svc.reject(staff, id, "  ").code()); assertTrue(svc.reject(staff, id, "Data palsu").ok());
        assertTrue(svc.ownHistory(u, 0, 50).stream().anyMatch(h -> h.type().equals("REJECTED") && h.detail().contains("Data palsu")));
        assertTrue(svc.startRegistration(staff, u, "P").ok(), "can re-apply after rejection");
    }
    @Test void permissionsEnforcedServerSideAndUntrustIsImmediate() {
        UUID n = UUID.randomUUID(); Actor nobody = new Actor(n, "N", Role.NONE);
        assertEquals("NO_PERMISSION", svc.startRegistration(nobody, UUID.randomUUID(), "X").code());
        assertEquals("NO_PERMISSION", svc.trust(staff, UUID.randomUUID(), "X").code(), "trusted cannot manage trusted");
        assertEquals("NO_PERMISSION", svc.untrust(staff, adminId, "A").code());
        Citizen c = issue("Cora Dawnbringer", "03-03-2003", Race.DRAGON);
        assertTrue(svc.untrust(admin, staffId, "Staff").ok());
        Actor stale = staff; // stale object still claiming TRUSTED
        assertEquals("NO_PERMISSION", svc.revoke(stale, c.idNumber(), false, "x").code()); assertEquals("NO_PERMISSION", svc.auditLog(stale, 0, 10).code());
        assertEquals(Role.NONE, svc.actorFor(staffId, "Staff", false).role());
    }
    @Test void editStoresBeforeAfterAndKeepsNumber() {
        Citizen c = issue("Dara Moonfall", "04-04-2004", Race.ELF);
        Citizen e = svc.edit(staff, c.idNumber(), "Dara Moonfall Vale", null, Race.HUMAN).value();
        assertEquals(c.idNumber(), e.idNumber()); assertEquals("Dara Moonfall Vale", e.name()); assertEquals(Race.HUMAN, e.race());
        assertEquals("NO_CHANGE", svc.edit(staff, c.idNumber(), null, null, null).code());
        assertTrue(svc.auditLog(admin, 0, 50).value().stream().anyMatch(a -> a.action().equals("CITIZEN_EDIT") && a.detail().contains("Dara Moonfall") && a.detail().contains("->")));
        assertEquals("NAME_TAKEN", svc.edit(staff, c.idNumber(), "Dara Moonfall", null, null).code(), "old issued name stays reserved");
    }
    @Test void normalRevokeAllowsReapplyKeepsHistoryAndNeverReusesNumberOrName() {
        UUID u = UUID.randomUUID(); Citizen c = issue(u, "Eron Blackwood", "05-05-2005", Race.HUMAN);
        assertTrue(svc.revoke(staff, c.idNumber(), false, "").ok()); assertTrue(svc.activeCitizen(u).isEmpty());
        assertTrue(svc.startRegistration(staff, u, "P").ok());
        assertEquals("NAME_TAKEN", svc.submitApplication(u, "Eron Blackwood", "05-05-2005", Race.HUMAN).code());
        Citizen c2 = svc.approve(staff, svc.submitApplication(u, "Eron Blackwood Jr", "05-05-2005", Race.HUMAN).value().id()).value();
        assertNotEquals(c.idNumber(), c2.idNumber()); assertTrue(svc.ownHistory(u, 0, 100).stream().anyMatch(h -> h.type().equals("REVOKED")));
    }
    @Test void permanentRevokeBlocksAndAppealFlow() {
        UUID u = UUID.randomUUID(); Citizen c = issue(u, "Fenn Ashgrove", "06-06-2006", Race.BEAST);
        assertEquals("REASON_REQUIRED", svc.revoke(staff, c.idNumber(), true, "").code()); assertTrue(svc.revoke(staff, c.idNumber(), true, "Pemalsuan").ok());
        assertTrue(svc.isBlocked(u)); assertEquals("BLOCKED", svc.startRegistration(staff, u, "P").code());
        assertEquals("NOT_BLOCKED", svc.fileAppeal(UUID.randomUUID(), "x").code());
        Appeal a = svc.fileAppeal(u, "Saya tidak bersalah").value(); assertEquals("PENDING_EXISTS", svc.fileAppeal(u, "lagi").code());
        assertEquals("NO_PERMISSION", svc.decideAppeal(staff, a.id(), true, "").code(), "trusted cannot decide appeals");
        assertTrue(svc.decideAppeal(admin, a.id(), false, "Bukti kuat").ok()); assertTrue(svc.isBlocked(u), "rejected -> still blocked");
        assertEquals("COOLDOWN", svc.fileAppeal(u, "lagi").code()); clock.advanceDays(7);
        Appeal a2 = svc.fileAppeal(u, "Banding kedua").value(); assertTrue(svc.decideAppeal(admin, a2.id(), true, "").ok());
        assertFalse(svc.isBlocked(u)); assertTrue(svc.startRegistration(staff, u, "P").ok());
        assertTrue(svc.ownHistory(u, 0, 100).stream().anyMatch(h -> h.type().equals("APPEAL_ACCEPTED")));
    }
    @Test void nameChangeFlowWithThirtyDayCooldownFromApproval() {
        UUID u = UUID.randomUUID(); Citizen c = issue(u, "Gale Ironvale", "07-07-2007", Race.HUMAN);
        assertEquals("BAD_NAME", svc.requestNameChange(u, "Gale").code()); assertEquals("SAME_NAME", svc.requestNameChange(u, "gale IRONVALE").code());
        NameChange n = svc.requestNameChange(u, "Gale Ironvale II").value(); assertEquals("PENDING_EXISTS", svc.requestNameChange(u, "Gale Ironvale III").code());
        assertEquals("REASON_REQUIRED", svc.rejectNameChange(staff, n.id(), "").code()); assertTrue(svc.rejectNameChange(staff, n.id(), "Tidak cocok").ok());
        NameChange n2 = svc.requestNameChange(u, "Gale Ironvale II").value(); // immediate re-request after rejection
        clock.advanceDays(3); Citizen after = svc.approveNameChange(staff, n2.id()).value();
        assertEquals("Gale Ironvale II", after.name()); assertEquals(c.idNumber(), after.idNumber());
        assertEquals("COOLDOWN", svc.requestNameChange(u, "Gale Ironvale IV").code());
        clock.advanceDays(29); assertEquals("COOLDOWN", svc.requestNameChange(u, "Gale Ironvale IV").code());
        clock.advanceDays(1); assertTrue(svc.requestNameChange(u, "Gale Ironvale IV").ok());
        assertTrue(svc.nameChangesOf(c.idNumber()).stream().anyMatch(x -> x.oldName().equals("Gale Ironvale") && x.status().equals("APPROVED")));
        assertEquals("NAME_TAKEN", svc.checkName("Gale Ironvale", null, null).code());
    }
    @Test void uuidMoveKeepsNumberHistoryAndVerifies() {
        UUID oldU = UUID.randomUUID(), newU = UUID.randomUUID(); Citizen c = issue(oldU, "Hale Stormborn", "08-08-2008", Race.DRAGON);
        assertEquals("NO_PERMISSION", svc.moveUuid(staff, c.idNumber(), oldU, newU, true).code());
        assertEquals("UNVERIFIED", svc.moveUuid(admin, c.idNumber(), oldU, newU, false).code());
        assertEquals("OLD_MISMATCH", svc.moveUuid(admin, c.idNumber(), UUID.randomUUID(), newU, true).code());
        assertEquals("SAME_UUID", svc.moveUuid(admin, c.idNumber(), oldU, oldU, true).code());
        Citizen other = issue("Ilse Frostmere", "09-09-2009", Race.ELF); assertEquals("TARGET_HAS_ID", svc.moveUuid(admin, c.idNumber(), oldU, other.uuid(), true).code());
        Citizen m = svc.moveUuid(admin, c.idNumber(), oldU, newU, true).value(); assertEquals(c.idNumber(), m.idNumber()); assertEquals(newU, m.uuid());
        assertTrue(svc.activeCitizen(oldU).isEmpty()); assertTrue(svc.ownHistory(newU, 0, 100).stream().anyMatch(h -> h.type().equals("ISSUED")), "history follows the card");
        assertTrue(svc.auditLog(admin, 0, 100).value().stream().anyMatch(a -> a.action().equals("UUID_MOVE") && a.detail().contains(oldU.toString()) && a.detail().contains(newU.toString())));
    }
    @Test void historyAccessAndPersistenceAcrossRestart() throws Exception {
        UUID u = UUID.randomUUID(); Citizen c = issue(u, "Jory Emberfall", "10-10-2010", Race.BEAST); svc.revoke(staff, c.idNumber(), false, "x");
        int before = svc.ownHistory(u, 0, 100).size(); assertTrue(before >= 4);
        assertEquals("NO_PERMISSION", svc.historyOf(new Actor(UUID.randomUUID(), "N", Role.NONE), c.idNumber(), 0, 10).code());
        db.close(); clock.advanceDays(400); db = new Db(url()); svc = new IdentityService(db, clock, Settings.defaults());
        assertEquals(before, svc.ownHistory(u, 0, 100).size()); assertEquals(Status.REVOKED, svc.citizen(c.idNumber()).orElseThrow().status());
        assertTrue(svc.isTrusted(staffId)); assertEquals("VYR-000002", issue("Kira Dawnwatch", "11-11-2011", Race.ELF).idNumber(), "sequence survives restart");
    }
    @Test void notificationsDeliveredOnce() { UUID u = UUID.randomUUID(); issue(u, "Lena Brightwater", "12-12-2012", Race.HUMAN); assertFalse(svc.takeNotifications(u).isEmpty()); assertTrue(svc.takeNotifications(u).isEmpty()); }
    @Test void concurrentApprovalsProduceUniqueSequentialNumbers() throws Exception {
        List<Integer> ids = new ArrayList<>(); for (int i = 0; i < 8; i++) { UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P");
            ids.add(svc.submitApplication(u, "Name" + (char) ('A' + i) + " Concurrent", "01-01-2000", Race.HUMAN).value().id()); }
        ExecutorService ex = Executors.newFixedThreadPool(8); List<Future<Result<Citizen>>> fs = new ArrayList<>();
        for (int id : ids) { fs.add(ex.submit(() -> svc.approve(staff, id))); fs.add(ex.submit(() -> svc.approve(staff, id))); } // each app approved twice concurrently
        Set<String> numbers = new TreeSet<>(); int ok = 0; for (Future<Result<Citizen>> f : fs) { Result<Citizen> r = f.get(); if (r.ok()) { ok++; numbers.add(r.value().idNumber()); } }
        ex.shutdown(); assertEquals(8, ok, "exactly one approval per application"); assertEquals(8, numbers.size());
        assertEquals("VYR-000001", ((TreeSet<String>) numbers).first()); assertEquals("VYR-000008", ((TreeSet<String>) numbers).last());
    }
    @Test void invalidInputsAndOfflineFlows() {
        assertEquals("BAD_RACE", svc.submitApplication(UUID.randomUUID(), "Mara Nightshade", "01-01-2000", null).code());
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P");
        assertEquals("BAD_DATE", svc.submitApplication(u, "Mara Nightshade", "31-02-2000", Race.ELF).code()); assertEquals("BAD_NAME", svc.submitApplication(u, "Mara", "01-01-2000", Race.ELF).code());
        assertEquals("NOT_FOUND", svc.approve(staff, 9999).code()); assertEquals("NOT_FOUND", svc.revoke(staff, "VYR-999999", false, "").code());
        assertEquals("NO_CITIZEN", svc.requestNameChange(UUID.randomUUID(), "Some Name").code());
        assertEquals(0, svc.citizens("%", 0, 10).size(), "LIKE wildcards are escaped");
    }
}
