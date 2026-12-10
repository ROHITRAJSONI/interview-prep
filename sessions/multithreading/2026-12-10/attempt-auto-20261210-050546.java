// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/** Thread-safe token-bucket rate limiter with an injectable clock (nanoseconds). */
public class Solution {

    static final class TokenBucket {
        private final long capacity;
        private final double refillPerNano;
        private final LongSupplier clock;
        private final ReentrantLock lock = new ReentrantLock();
        private double tokens;
        private long lastRefill;

        TokenBucket(long capacity, double permitsPerSecond, LongSupplier clock) {
            if (capacity <= 0 || permitsPerSecond <= 0) throw new IllegalArgumentException("must be > 0");
            this.capacity = capacity;
            this.refillPerNano = permitsPerSecond / 1_000_000_000.0;
            this.clock = clock;
            this.tokens = capacity;
            this.lastRefill = clock.getAsLong();
        }

        boolean tryAcquire() { return tryAcquire(1); }

        boolean tryAcquire(int permits) {
            if (permits <= 0 || permits > capacity) throw new IllegalArgumentException("bad permits");
            lock.lock();
            try {
                refill();
                if (tokens >= permits) {
                    tokens -= permits;
                    return true;
                }
                return false;
            } finally {
                lock.unlock();
            }
        }

        private void refill() {
            long now = clock.getAsLong();
            long elapsed = now - lastRefill;
            if (elapsed > 0) { // guard against clock going backwards
                tokens = Math.min(capacity, tokens + elapsed * refillPerNano);
                lastRefill = now;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        // Deterministic test with a fake clock: capacity 5, 2 permits/sec.
        long[] now = {0};
        TokenBucket b = new TokenBucket(5, 2.0, () -> now[0]);
        int ok = 0;
        for (int i = 0; i < 8; i++) if (b.tryAcquire()) ok++;
        System.out.println("burst granted = " + ok);            // 5
        now[0] += TimeUnit.SECONDS.toNanos(1);                  // +2 tokens
        System.out.println(b.tryAcquire() + " " + b.tryAcquire() + " " + b.tryAcquire()); // true true false
        now[0] += TimeUnit.SECONDS.toNanos(100);                // refill capped at 5
        int ok2 = 0;
        for (int i = 0; i < 10; i++) if (b.tryAcquire()) ok2++;
        System.out.println("after long idle granted = " + ok2);  // 5

        // Concurrency test: 8 threads hammer a bucket with a frozen clock; exactly 1000 grants.
        TokenBucket c = new TokenBucket(1000, 1.0, () -> 0L);
        AtomicInteger granted = new AtomicInteger();
        Thread[] ts = new Thread[8];
        for (int t = 0; t < ts.length; t++) {
            ts[t] = new Thread(() -> {
                for (int i = 0; i < 1000; i++) if (c.tryAcquire()) granted.incrementAndGet();
            });
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        System.out.println("concurrent granted = " + granted.get()); // 1000
    }
}
