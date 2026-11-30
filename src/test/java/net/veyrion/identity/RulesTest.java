package net.veyrion.identity;
import net.veyrion.identity.core.*;
import org.junit.jupiter.api.Test;
import java.time.*; import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class RulesTest {
    static boolean valid(String s) { try { NameRules.validate(s); return true; } catch (Biz e) { return false; } }
    @Test void validNames() { assertTrue(valid("Leon de Viance")); assertTrue(valid("Vian de Viance")); assertTrue(valid("Leon de Viance II")); assertTrue(valid("Jean-Luc D'Arc")); assertTrue(valid("Leon de Viance 3")); }
    @Test void invalidNames() { assertFalse(valid("Leon")); assertFalse(valid("Leon 2")); assertFalse(valid("")); assertFalse(valid("Leon de Viance!")); assertFalse(valid("- -")); assertFalse(valid("A".repeat(16) + " " + "B".repeat(16))); }
    @Test void lengthBoundary() { assertTrue(valid("A".repeat(15) + " " + "B".repeat(16))); }
    @Test void normalizeAndKey() { assertEquals("Leon de Viance", NameRules.normalize("  Leon   de  Viance ")); assertEquals(NameRules.key("LEON de viance"), NameRules.key("leon DE Viance")); }
    @Test void age() { LocalDate t = LocalDate.of(2026, 11, 29);
        assertEquals(26, AgeCalc.age(LocalDate.of(2000, 11, 29), t)); assertEquals(25, AgeCalc.age(LocalDate.of(2000, 11, 30), t));
        assertEquals(25, AgeCalc.age(LocalDate.of(2000, 2, 29), LocalDate.of(2026, 2, 28))); assertEquals(26, AgeCalc.age(LocalDate.of(2000, 2, 29), LocalDate.of(2026, 3, 1))); }
    @Test void dateParsing() { LocalDate t = LocalDate.of(2026, 11, 29);
        for (String b : new String[]{"31-02-2000", "1-1-2000", "2000-01-01", "01-13-2000", "30-11-2026", "abc", ""}) assertThrows(Biz.class, () -> AgeCalc.parse(b, t), b);
        assertEquals(t, AgeCalc.parse("29-11-2026", t)); }
    @Test void shareCooldownNotResetByClose() { TestClock c = new TestClock(); ShareRules.Cooldown cd = new ShareRules.Cooldown(c, 10_000); UUID u = UUID.randomUUID();
        assertEquals(0, cd.tryUse(u)); c.advanceMs(9_999); assertEquals(1, cd.tryUse(u)); c.advanceMs(1); assertEquals(0, cd.tryUse(u)); }
    @Test void radiusExactlyFive() { assertTrue(ShareRules.withinRadius(true, 3, 4, 0, 5)); assertFalse(ShareRules.withinRadius(true, 3, 4, 0.01, 5)); assertFalse(ShareRules.withinRadius(false, 0, 0, 0, 5)); }
    @Test void consentTimeoutAndSpam() { TestClock c = new TestClock(); ShareRules.Consent cs = new ShareRules.Consent(c, 30_000, 5_000); UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var q = cs.create(a, b); assertTrue(q.ok()); assertFalse(cs.create(a, b).ok());
        assertEquals("NOT_TARGET", cs.respond(q.value().id(), a).code()); c.advanceMs(29_999); assertTrue(cs.respond(q.value().id(), b).ok()); assertEquals("GONE", cs.respond(q.value().id(), b).code());
        c.advanceMs(10_000); var q2 = cs.create(a, b); assertTrue(q2.ok()); c.advanceMs(30_000); assertEquals("EXPIRED", cs.respond(q2.value().id(), b).code()); }
}
