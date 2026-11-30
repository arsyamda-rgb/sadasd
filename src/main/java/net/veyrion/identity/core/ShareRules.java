package net.veyrion.identity.core;
import java.time.Clock;
import java.util.*;

/** Pure rules for /ki tunjuk (cooldown, radius) and /ki lihat (consent requests, timeout, anti-spam). */
public final class ShareRules {
    private ShareRules() {}
    /** Exactly 5 blocks inclusive, same world only. */
    public static boolean withinRadius(boolean sameWorld, double dx, double dy, double dz, double radius) {
        return sameWorld && dx * dx + dy * dy + dz * dz <= radius * radius;
    }

    public static final class Cooldown {
        private final Clock clock; private final long ms; private final Map<UUID, Long> last = new HashMap<>();
        public Cooldown(Clock clock, long ms) { this.clock = clock; this.ms = ms; }
        /** @return 0 if allowed (and starts cooldown), otherwise remaining ms. Closing a card never calls reset. */
        public synchronized long tryUse(UUID u) {
            long now = clock.millis(); Long l = last.get(u);
            if (l != null && now - l < ms) return ms - (now - l);
            last.put(u, now); return 0;
        }
    }

    public record Req(UUID id, UUID requester, UUID target, long expiresAt) {}
    public static final class Consent {
        private final Clock clock; private final long timeoutMs, spamMs;
        private final Map<UUID, Req> open = new HashMap<>(); private final Map<UUID, Long> lastByRequester = new HashMap<>();
        public Consent(Clock clock, long timeoutMs, long spamMs) { this.clock = clock; this.timeoutMs = timeoutMs; this.spamMs = spamMs; }
        public synchronized Result<Req> create(UUID requester, UUID target) {
            long now = clock.millis(); purge(now);
            if (requester.equals(target)) return Result.err("SELF", "Gunakan /ki tunjuk untuk menunjukkan KTP-mu sendiri.");
            Long l = lastByRequester.get(requester);
            if (l != null && now - l < spamMs) return Result.err("SPAM", "Tunggu " + ((spamMs - (now - l) + 999) / 1000) + " detik sebelum meminta lagi.");
            for (Req r : open.values()) if (r.requester().equals(requester) && r.target().equals(target)) return Result.err("DUPLICATE", "Permintaanmu masih menunggu jawaban.");
            Req r = new Req(UUID.randomUUID(), requester, target, now + timeoutMs);
            open.put(r.id(), r); lastByRequester.put(requester, now); return Result.ok(r);
        }
        /** One-shot; only the target may answer; expired requests fail with EXPIRED. */
        public synchronized Result<Req> respond(UUID id, UUID responder) {
            long now = clock.millis(); Req r = open.remove(id);
            if (r == null) return Result.err("GONE", "Permintaan sudah tidak berlaku.");
            if (!r.target().equals(responder)) { open.put(id, r); return Result.err("NOT_TARGET", "Permintaan ini bukan untukmu."); }
            if (now >= r.expiresAt()) return Result.err("EXPIRED", "Permintaan sudah kedaluwarsa.");
            return Result.ok(r);
        }
        public synchronized List<Req> purge(long now) {
            List<Req> gone = new ArrayList<>();
            for (Iterator<Req> i = open.values().iterator(); i.hasNext();) { Req r = i.next(); if (now >= r.expiresAt()) { gone.add(r); i.remove(); } }
            return gone;
        }
        public synchronized List<Req> purge() { return purge(clock.millis()); }
        public synchronized int size() { return open.size(); }
    }
}
