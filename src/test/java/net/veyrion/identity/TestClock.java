package net.veyrion.identity;
import java.time.*;
public final class TestClock extends Clock {
    private volatile long ms = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli();
    @Override public ZoneId getZone() { return ZoneOffset.UTC; } @Override public Clock withZone(ZoneId z) { return this; }
    @Override public Instant instant() { return Instant.ofEpochMilli(ms); } @Override public long millis() { return ms; }
    public void advanceHours(long h) { ms += h * 3_600_000L; } public void advanceDays(long d) { advanceHours(d * 24); } public void advanceMs(long m) { ms += m; }
}
