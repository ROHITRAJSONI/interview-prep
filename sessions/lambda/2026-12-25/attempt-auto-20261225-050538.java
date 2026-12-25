// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Webhook receiver logic for an API Gateway-triggered Lambda:
 * HMAC-SHA256 signature check, timestamp tolerance, replay protection.
 */
public class Solution {

    record Response(int status, String body) {}

    /** Stand-in for a DynamoDB conditional put (attribute_not_exists) with TTL. */
    interface ReplayStore {
        /** @return true if the id was newly recorded, false if already seen. */
        boolean putIfAbsent(String eventId, long expiresAtEpochSec);
    }

    static class InMemoryReplayStore implements ReplayStore {
        private final Map<String, Long> seen = new ConcurrentHashMap<>();
        private final Clock clock;
        InMemoryReplayStore(Clock clock) { this.clock = clock; }
        @Override public boolean putIfAbsent(String id, long exp) {
            long now = clock.instant().getEpochSecond();
            // compute() is atomic per key: treat expired entries as absent
            boolean[] added = {false};
            seen.compute(id, (k, old) -> {
                if (old == null || old <= now) { added[0] = true; return exp; }
                return old;
            });
            return added[0];
        }
    }

    static class WebhookHandler {
        private final byte[] secret;
        private final long toleranceSec;
        private final Clock clock;
        private final ReplayStore store;

        WebhookHandler(byte[] secret, long toleranceSec, Clock clock, ReplayStore store) {
            this.secret = secret; this.toleranceSec = toleranceSec;
            this.clock = clock; this.store = store;
        }

        /** Header names are case-insensitive in HTTP; API Gateway may not normalise them. */
        Response handle(Map<String, String> rawHeaders, String rawBody) {
            Map<String, String> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            if (rawHeaders != null) h.putAll(rawHeaders);

            String ts = h.get("X-Timestamp");
            String sig = h.get("X-Signature");
            String eventId = h.get("X-Event-Id");
            if (ts == null || sig == null || eventId == null || rawBody == null) {
                return new Response(400, "missing headers or body");
            }
            long tsSec;
            try { tsSec = Long.parseLong(ts); }
            catch (NumberFormatException e) { return new Response(400, "bad timestamp"); }

            long now = clock.instant().getEpochSecond();
            if (Math.abs(now - tsSec) > toleranceSec) {
                return new Response(401, "stale timestamp");
            }

            // Sign timestamp + body so the timestamp cannot be swapped by an attacker.
            byte[] expected;
            try { expected = hmac(ts + "." + rawBody); }
            catch (GeneralSecurityException e) { return new Response(500, "crypto error"); }

            byte[] provided = fromHex(sig);
            if (provided == null || !MessageDigest.isEqual(expected, provided)) { // constant time
                return new Response(401, "invalid signature");
            }

            // Only record AFTER authentication, otherwise anyone can poison the store.
            if (!store.putIfAbsent(eventId, tsSec + 2 * toleranceSec)) {
                return new Response(200, "duplicate ignored"); // ack so the sender stops retrying
            }
            return new Response(202, "accepted");
        }

        byte[] hmac(String data) throws GeneralSecurityException {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        }
    }

    static byte[] fromHex(String s) {
        if (s.length() % 2 != 0) return null;
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(2 * i), 16);
            int lo = Character.digit(s.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** Minimal mutable clock for the demo. */
    static class FixedClock extends Clock {
        Instant now;
        FixedClock(Instant i) { now = i; }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    public static void main(String[] args) throws Exception {
        FixedClock clock = new FixedClock(Instant.parse("2026-12-25T10:00:00Z"));
        WebhookHandler h = new WebhookHandler("s3cret".getBytes(StandardCharsets.UTF_8),
                300, clock, new InMemoryReplayStore(clock));

        String body = "{\"type\":\"payment.settled\",\"amount\":1250}";
        String ts = String.valueOf(clock.instant().getEpochSecond());
        String sig = toHex(h.hmac(ts + "." + body));

        Map<String, String> ok = new HashMap<>();
        ok.put("x-timestamp", ts); ok.put("X-SIGNATURE", sig); ok.put("X-Event-Id", "evt_1");

        System.out.println("valid      -> " + h.handle(ok, body));
        System.out.println("replay     -> " + h.handle(ok, body));
        System.out.println("tampered   -> " + h.handle(ok, body.replace("1250", "9999")));

        Map<String, String> evt2 = new HashMap<>(ok);
        evt2.put("X-Event-Id", "evt_2");
        evt2.put("X-Signature", "zz");
        System.out.println("bad hex    -> " + h.handle(evt2, body));

        clock.now = clock.now.plusSeconds(600);
        Map<String, String> stale = new HashMap<>(ok);
        stale.put("X-Event-Id", "evt_3");
        System.out.println("stale      -> " + h.handle(stale, body));
        System.out.println("no headers -> " + h.handle(new HashMap<>(), body));
    }
}
