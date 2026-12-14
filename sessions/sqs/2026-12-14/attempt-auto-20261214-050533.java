// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Visibility-timeout heartbeat: keeps a message invisible while a long job runs. */
public class Solution {

    /** Minimal view of the SQS API we need (real impl wraps SqsClient). */
    interface QueueClient {
        void changeVisibility(String receiptHandle, int seconds);
        void delete(String receiptHandle);
    }

    /** Thrown when the lease can no longer be extended (e.g. message already redelivered). */
    static class LeaseLostException extends RuntimeException {
        LeaseLostException(String m, Throwable c) { super(m, c); }
    }

    static final class HeartbeatProcessor implements AutoCloseable {
        private final QueueClient client;
        private final ScheduledExecutorService scheduler;
        private final int visibilitySeconds;
        private final long maxTotalSeconds; // SQS hard cap is 12h from first receive

        HeartbeatProcessor(QueueClient client, ScheduledExecutorService scheduler,
                           int visibilitySeconds, long maxTotalSeconds) {
            this.client = client;
            this.scheduler = scheduler;
            this.visibilitySeconds = visibilitySeconds;
            this.maxTotalSeconds = maxTotalSeconds;
        }

        /** Runs job; extends visibility every visibility/3 seconds; deletes only on success. */
        <T> T process(String receiptHandle, Callable<T> job, long periodMillis) throws Exception {
            long start = System.nanoTime();
            ScheduledFuture<?> hb = scheduler.scheduleAtFixedRate(() -> {
                long elapsed = Duration.ofNanos(System.nanoTime() - start).toSeconds();
                if (elapsed + visibilitySeconds > maxTotalSeconds) {
                    return; // never extend past cap; let it reappear
                }
                try {
                    client.changeVisibility(receiptHandle, visibilitySeconds);
                } catch (RuntimeException e) {
                    // fixed-rate task is suppressed after an exception; swallow so we retry next tick
                }
            }, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
            try {
                T result = job.call();
                hb.cancel(false);
                client.delete(receiptHandle); // only after success
                return result;
            } finally {
                hb.cancel(false); // always stop heartbeat; failure => message reappears after timeout
            }
        }

        @Override public void close() { scheduler.shutdownNow(); }
    }

    // ---- demo with a fake queue ----
    static class FakeQueue implements QueueClient {
        final AtomicInteger extensions = new AtomicInteger();
        final List<String> deleted = new CopyOnWriteArrayList<>();
        public void changeVisibility(String h, int s) { extensions.incrementAndGet(); }
        public void delete(String h) { deleted.add(h); }
    }

    public static void main(String[] args) throws Exception {
        FakeQueue q = new FakeQueue();
        try (HeartbeatProcessor p = new HeartbeatProcessor(
                q, Executors.newSingleThreadScheduledExecutor(), 30, 43_200)) {
            String r = p.process("rh-1", () -> { Thread.sleep(350); return "ok"; }, 100);
            System.out.println("result=" + r + " deleted=" + q.deleted
                    + " extended>=2: " + (q.extensions.get() >= 2));

            FakeQueue q2 = new FakeQueue();
            HeartbeatProcessor p2 = new HeartbeatProcessor(
                    q2, Executors.newSingleThreadScheduledExecutor(), 30, 43_200);
            try {
                p2.process("rh-2", () -> { throw new IllegalStateException("boom"); }, 100);
            } catch (IllegalStateException e) {
                System.out.println("failed=" + e.getMessage() + " deleted=" + q2.deleted);
            } finally { p2.close(); }
        }
    }
}
