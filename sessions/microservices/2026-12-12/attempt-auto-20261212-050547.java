// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Per-client token-bucket rate limiter for an API gateway. Thread-safe, injectable clock. */
public class Solution {

    static final class TokenBucketLimiter {
        private final long capacity;
        private final double refillPerNano;
        private final LongSupplier nanoClock;
        private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

        TokenBucketLimiter(long capacity, double tokensPerSecond, LongSupplier nanoClock) {
            if (capacity <= 0 || tokensPerSecond <= 0) throw new IllegalArgumentException("positive values required");
            this.capacity = capacity;
            this.refillPerNano = tokensPerSecond / 1_000_000_000.0;
            this.nanoClock = nanoClock;
        }

        /** Result carries retry-after so the gateway can emit a 429 with Retry-After. */
        record Decision(boolean allowed, long retryAfterMillis) {}

        Decision tryAcquire(String clientId) {
            Bucket b = buckets.computeIfAbsent(clientId, k -> new Bucket(capacity, nanoClock.getAsLong()));
            synchronized (b) { // per-client lock: no global contention
                long now = nanoClock.getAsLong();
                b.tokens = Math.min(capacity, b.tokens + (now - b.lastRefill) * refillPerNano);
                b.lastRefill = now;
                if (b.tokens >= 1.0) {
                    b.tokens -= 1.0;
                    return new Decision(true, 0);
                }
                double missing = 1.0 - b.tokens;
                long waitNanos = (long) Math.ceil(missing / refillPerNano);
                return new Decision(false, (waitNanos + 999_999) / 1_000_000);
            }
        }

        private static final class Bucket {
            double tokens;
            long lastRefill;
            Bucket(double tokens, long lastRefill) { this.tokens = tokens; this.lastRefill = lastRefill; }
        }
    }

    public static void main(String[] args) {
        long[] now = {0};
        TokenBucketLimiter l = new TokenBucketLimiter(3, 1.0, () -> now[0]); // burst 3, 1 token/s
        for (int i = 1; i <= 4; i++) System.out.println("t=0s req" + i + " -> " + l.tryAcquire("A"));
        System.out.println("other client -> " + l.tryAcquire("B"));
        now[0] = 1_000_000_000L; // +1s
        System.out.println("t=1s req -> " + l.tryAcquire("A"));
        System.out.println("t=1s req -> " + l.tryAcquire("A"));
        now[0] = 100_000_000_000L; // long idle: capped at capacity
        int ok = 0;
        for (int i = 0; i < 10; i++) if (l.tryAcquire("A").allowed()) ok++;
        System.out.println("after long idle, allowed of 10 = " + ok);
    }
}
