package net.veyrion.identity;

import net.veyrion.identity.core.*;
import net.veyrion.identity.core.Models.*;
import net.veyrion.identity.gui.*;
import net.veyrion.identity.hud.CardData;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;

/** Drives every page through a fake GuiContext: navigation, button wiring, permissions and visual-system consistency. */
class GuiTest {
    @TempDir Path dir; TestClock clock; Db db; IdentityService svc; Pages pages; Actor admin, staff;
    final UUID adminId = UUID.randomUUID(), staffId = UUID.randomUUID();

    final class Fake implements GuiContext {
        final UUID me; final String name; Role role; final Deque<Supplier<Page>> stack = new ArrayDeque<>(); final Deque<String> answers = new ArrayDeque<>();
        final List<String> said = new ArrayList<>(), errors = new ArrayList<>(); final List<CardData> cards = new ArrayList<>(); boolean closed; final Set<String> pagesSeen = new LinkedHashSet<>();
        Fake(UUID me, String name, Role role) { this.me = me; this.name = name; this.role = role; }
        public UUID viewer() { return me; } public String viewerName() { return name; }
        public Actor actor() { return svc.actorFor(me, name, role == Role.ADMIN); }
        public void open(Supplier<Page> p) { stack.push(p); } public void replace(Supplier<Page> p) { if (!stack.isEmpty()) stack.pop(); stack.push(p); }
        public void back() { if (!stack.isEmpty()) stack.pop(); if (stack.isEmpty()) closed = true; }
        public void close() { closed = true; stack.clear(); }
        public void prompt(String t, String i, Consumer<String> cb) { cb.accept(answers.isEmpty() ? "" : answers.poll()); }
        public void say(String m) { said.add(m); } public void error(String m) { errors.add(m); } public void showCard(CardData c) { cards.add(c); }
        public boolean knownPlayer(UUID u) { return true; } public UUID resolvePlayer(String s) { try { return UUID.fromString(s); } catch (Exception e) { return null; } } public boolean canPromptHere() { return true; }
        Page cur() { Page p = stack.peek().get(); pagesSeen.add(p.titleKey); return p; }
        Page start(Supplier<Page> s) { stack.clear(); closed = false; stack.push(s); return cur(); }
        void click(int slot) { Btn b = cur().slots.get(slot); assertNotNull(b, "no button at " + slot + " on " + cur().titleKey); b.click().accept(this); }
        int slotOf(String namePart) { Page p = cur(); for (var e : p.slots.entrySet()) if (e.getValue().name().contains(namePart)) return e.getKey(); fail("button '" + namePart + "' not on " + p.titleKey); return -1; }
    }
    Fake f(UUID u, String n, Role r) { return new Fake(u, n, r); }

    @BeforeEach void up() throws Exception { clock = new TestClock(); db = new Db("jdbc:sqlite:" + new File(dir.toFile(), "g.db").getAbsolutePath()); svc = new IdentityService(db, clock, Settings.defaults()); pages = new Pages(svc);
        admin = new Actor(adminId, "Admin", Role.ADMIN); svc.trust(admin, staffId, "Staff"); staff = svc.actorFor(staffId, "Staff", false); }
    @AfterEach void down() { db.close(); }

    @Test void fullRegistrationAndApprovalThroughGui() {
        UUID p = UUID.randomUUID(); svc.startRegistration(staff, p, "Pemain");
        Fake c = f(p, "Pemain", Role.NONE); c.start(() -> pages.citizenMenu(c)); c.click(c.slotOf("Ajukan KTP"));
        assertEquals("register_form", c.cur().titleKey);
        c.answers.add("Leon de Viance"); c.click(c.slotOf("Nama Karakter")); c.answers.add("12-05-1999"); c.click(c.slotOf("Tanggal Lahir"));
        c.click(c.slotOf("Ras")); assertEquals("race_select", c.cur().titleKey); c.click(c.slotOf("Elf")); assertEquals("register_form", c.cur().titleKey);
        c.click(c.slotOf("Pratinjau")); assertEquals(1, c.cards.size()); assertTrue(c.cards.get(0).preview());
        c.click(c.slotOf("Kirim")); assertTrue(svc.pendingApplication(p).isPresent(), c.errors.toString());
        Fake s = f(staffId, "Staff", Role.TRUSTED); s.start(() -> pages.mainAdmin(s)); s.click(s.slotOf("Pengajuan KTP")); assertEquals("applications", s.cur().titleKey);
        s.click(0); assertEquals("application_detail", s.cur().titleKey); s.click(s.slotOf("TERIMA")); assertEquals("applications", s.cur().titleKey);
        assertEquals(1, svc.countCitizens("")); assertTrue(svc.activeCitizen(p).isPresent());
        Fake c2 = f(p, "Pemain", Role.NONE); c2.start(() -> pages.citizenMenu(c2)); c2.click(c2.slotOf("KTP Saya")); assertEquals(1, c2.cards.size()); assertFalse(c2.cards.get(0).preview());
    }
    @Test void rejectionRequiresReasonInGui() {
        UUID p = UUID.randomUUID(); svc.startRegistration(staff, p, "P"); svc.submitApplication(p, "Aria Stonefield", "01-01-2000", Race.HUMAN);
        Fake s = f(staffId, "Staff", Role.TRUSTED); s.start(() -> pages.applicationDetail(s, svc.pendingApplication(p).get().id()));
        s.answers.add(""); s.click(s.slotOf("TOLAK")); assertTrue(svc.pendingApplication(p).isPresent()); assertFalse(s.errors.isEmpty());
        s.answers.add("Alasan jelas"); s.click(s.slotOf("TOLAK")); assertTrue(svc.pendingApplication(p).isEmpty());
    }
    @Test void citizensCannotOpenStaffPagesOrAct() {
        UUID p = UUID.randomUUID(); Fake c = f(p, "Biasa", Role.NONE);
        Page d = pages.mainAdmin(c); assertEquals("citizen_menu", d.titleKey); assertFalse(c.errors.isEmpty());
        for (Supplier<Page> sp : List.<Supplier<Page>>of(() -> pages.applications(c, 0), () -> pages.residents(c, "", 0), () -> pages.audit(c, 0), () -> pages.nameRequests(c, 0), () -> pages.appeals(c, 0), () -> pages.history(c, "VYR-000001", 0)))
            assertEquals("citizen_menu", sp.get().titleKey);
    }
    @Test void untrustedStaffLosesGuiAccessImmediately() {
        Fake s = f(staffId, "Staff", Role.TRUSTED); assertEquals("main_admin", pages.mainAdmin(s).titleKey);
        svc.untrust(admin, staffId, "Staff"); assertEquals("citizen_menu", pages.mainAdmin(s).titleKey);
    }
    @Test void citizenDetailEditRevokeMoveAndHistoryFlows() {
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P"); svc.approve(staff, svc.submitApplication(u, "Dara Moonfall", "04-04-2004", Race.ELF).value().id());
        Fake a = f(adminId, "Admin", Role.ADMIN); a.start(() -> pages.residents(a, "dara", 0)); assertEquals(1, a.cur().slots.keySet().stream().filter(k -> k < 45).count());
        a.click(0); assertEquals("citizen_detail", a.cur().titleKey);
        a.click(a.slotOf("Pratinjau")); assertEquals(1, a.cards.size()); a.start(() -> pages.citizenDetail(a, "VYR-000001"));
        a.click(a.slotOf("Edit Data")); assertEquals("edit_identity", a.cur().titleKey); a.answers.add("Dara Moonfall Vale"); a.click(a.slotOf("Nama Karakter")); a.click(a.slotOf("Simpan"));
        assertEquals("Dara Moonfall Vale", svc.citizen("VYR-000001").get().name());
        a.start(() -> pages.citizenDetail(a, "VYR-000001")); a.click(a.slotOf("Riwayat")); assertEquals("history", a.cur().titleKey);
        UUID nu = UUID.randomUUID(); a.start(() -> pages.citizenDetail(a, "VYR-000001")); a.answers.add(nu.toString()); a.click(a.slotOf("Pindahkan")); assertEquals("confirm", a.cur().titleKey); a.click(11);
        assertEquals(nu, svc.citizen("VYR-000001").get().uuid());
        a.start(() -> pages.citizenDetail(a, "VYR-000001")); a.answers.add("Melanggar"); a.click(a.slotOf("Cabut PERMANEN")); a.click(11); assertEquals(Status.PERMA_REVOKED, svc.citizen("VYR-000001").get().status());
        Fake sf = f(staffId, "Staff", Role.TRUSTED); sf.start(() -> pages.citizenDetail(sf, "VYR-000001")); sf.answers.add(UUID.randomUUID().toString()); sf.click(sf.slotOf("Pindahkan")); assertFalse(sf.errors.isEmpty(), "trusted cannot move UUID");
    }
    @Test void appealAndNameChangeFlowsThroughGui() {
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P"); Citizen c = svc.approve(staff, svc.submitApplication(u, "Gale Ironvale", "07-07-2007", Race.HUMAN).value().id()).value();
        Fake cz = f(u, "Gale", Role.NONE); cz.start(() -> pages.citizenMenu(cz)); cz.answers.add("Gale Ironvale II"); cz.click(cz.slotOf("Ganti Nama")); assertTrue(svc.pendingNameChangeOf(u).isPresent());
        Fake s = f(staffId, "Staff", Role.TRUSTED); s.start(() -> pages.nameRequests(s, 0)); s.click(0); assertEquals("name_request_detail", s.cur().titleKey); s.click(s.slotOf("TERIMA")); assertEquals("Gale Ironvale II", svc.citizen(c.idNumber()).get().name());
        svc.revoke(staff, c.idNumber(), true, "x"); cz.start(() -> pages.citizenMenu(cz)); cz.answers.add("Saya mohon banding"); cz.click(cz.slotOf("Banding")); assertTrue(svc.pendingAppealOf(u).isPresent());
        s.start(() -> pages.appeals(s, 0)); s.click(0); s.click(s.slotOf("TERIMA BANDING")); assertTrue(svc.pendingAppealOf(u).isPresent(), "trusted cannot decide");
        Fake a = f(adminId, "Admin", Role.ADMIN); a.start(() -> pages.appeals(a, 0)); a.click(0); a.click(a.slotOf("TERIMA BANDING")); a.click(11); assertFalse(svc.isBlocked(u));
        a.start(() -> pages.audit(a, 0)); assertTrue(a.cur().slots.size() > 3);
    }

    // ---------- visual-system consistency ----------
    static Set<String> textures() throws Exception { Path base = Path.of("src/main/resources/itemsadder/contents/veyrion/resourcepack/assets/veyrion/textures"); try (var st = Files.list(base)) { Set<String> s = new HashSet<>(); st.forEach(p -> s.add(p.getFileName().toString().replace(".png", ""))); return s; } }
    @Test void everyPageUsesRepaintedFrameWithMatchingRowsAndKnownIcons() throws Exception {
        Glyphs g = new Glyphs(false); Set<String> tex = textures();
        UUID u = UUID.randomUUID(); svc.startRegistration(staff, u, "P"); svc.approve(staff, svc.submitApplication(u, "Dara Moonfall", "04-04-2004", Race.ELF).value().id());
        UUID u2 = UUID.randomUUID(); svc.startRegistration(staff, u2, "P2"); int app = svc.submitApplication(u2, "Eron Blackwood", "05-05-2005", Race.HUMAN).value().id();
        svc.requestNameChange(u, "Dara Moonfall Vale"); UUID u3 = UUID.randomUUID(); svc.startRegistration(staff, u3, "P3"); Citizen c3 = svc.approve(staff, svc.submitApplication(u3, "Fenn Ashgrove", "06-06-2006", Race.BEAST).value().id()).value();
        svc.revoke(staff, c3.idNumber(), true, "x"); svc.fileAppeal(u3, "banding");
        Fake a = f(adminId, "Admin", Role.ADMIN); Pages.RegDraft rd = new Pages.RegDraft(); Citizen c = svc.citizen("VYR-000001").get();
        List<Page> all = List.of(pages.mainAdmin(a), pages.citizenMenu(a), pages.registerForm(a, rd), pages.raceSelect(a, rd), pages.applications(a, 0), pages.applicationDetail(a, app), pages.residents(a, "", 0),
                pages.citizenDetail(a, "VYR-000001"), pages.editIdentity(a, "VYR-000001", new Pages.EditDraft(c)), pages.nameRequests(a, 0), pages.nameRequestDetail(a, svc.pendingNameChanges(0, 1).get(0).id()),
                pages.history(a, null, 0), pages.history(a, "VYR-000001", 0), pages.appeals(a, 0), pages.appealDetail(a, svc.pendingAppeals(0, 1).get(0).id()), pages.audit(a, 0), pages.confirm(a, "x", List.of(), x -> {}));
        Set<String> keys = new HashSet<>();
        for (Page p : all) { keys.add(p.titleKey); assertTrue(g.has(p.titleKey), "frame glyph missing for " + p.titleKey); assertEquals(g.rowsOf(p.titleKey), p.rows, "frame rows mismatch " + p.titleKey);
            assertTrue(tex.contains("frame_" + p.titleKey), "frame texture missing for " + p.titleKey);
            for (var e : p.slots.entrySet()) { Btn b = e.getValue(); assertTrue(e.getKey() < p.rows * 9); assertNotNull(b.click()); if (b.head() == null && !"head".equals(b.icon())) assertTrue(tex.contains(b.icon()), "unknown icon " + b.icon() + " on " + p.titleKey); } }
        for (String k : new String[]{"main_admin", "citizen_menu", "register_form", "race_select", "applications", "application_detail", "residents", "citizen_detail", "edit_identity", "revoke", "name_requests", "name_request_detail", "history", "appeals", "appeal_detail", "audit", "confirm", "move_uuid"}) assertTrue(g.has(k) && tex.contains("frame_" + k), k);
    }
    @Test void itemsAdderConfigsDeclareEveryAssetOnce() throws Exception {
        String items = Files.readString(Path.of("src/main/resources/itemsadder/contents/veyrion/configs/items.yml")), gl = Files.readString(Path.of("src/main/resources/itemsadder/contents/veyrion/configs/glyphs.yml"));
        for (String t : textures()) { if (t.startsWith("frame_") || t.startsWith("ktp_")) assertTrue(gl.contains("  " + t + ":"), "glyph config missing " + t); else assertTrue(items.contains("  " + t + ":"), "item config missing " + t); }
        Set<Character> syms = new HashSet<>(); for (String l : Files.readAllLines(Path.of("src/main/resources/glyphs.properties"), StandardCharsets.UTF_8)) if (l.contains("=")) assertTrue(syms.add(l.split("=")[1].charAt(0)), "duplicate glyph symbol");
    }
}
