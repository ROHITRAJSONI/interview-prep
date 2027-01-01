// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Runs tasks with at most maxConcurrency in flight; fail-fast; results in input order. */
public class Solution {

    public static <T> List<T> runAll(List<Callable<T>> tasks, int maxConcurrency, ExecutorService pool)
            throws InterruptedException, ExecutionException {
        if (maxConcurrency < 1) throw new IllegalArgumentException("maxConcurrency");
        Semaphore permits = new Semaphore(maxConcurrency);
        List<Future<T>> futures = new ArrayList<>(tasks.size());
        CompletionService<T> cs = new ExecutorCompletionService<>(pool);
        // Submit from the caller thread, but throttle with permits released when a task ends.
        try {
            int submitted = 0, completed = 0;
            for (Callable<T> task : tasks) {
                // Drain finished ones first so a failure is noticed before we submit more.
                Future<T> done;
                while ((done = cs.poll()) != null) { done.get(); completed++; }
                permits.acquire();
                futures.add(cs.submit(() -> {
                    try { return task.call(); } finally { permits.release(); }
                }));
                submitted++;
            }
            while (completed < submitted) { cs.take().get(); completed++; }  // throws on first failure
            List<T> results = new ArrayList<>(futures.size());
            for (Future<T> f : futures) results.add(f.get());
            return results;
        } catch (InterruptedException | ExecutionException | RuntimeException e) {
            for (Future<T> f : futures) f.cancel(true);  // fail-fast: stop the rest
            throw e;
        }
    }

    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger peak = new java.util.concurrent.atomic.AtomicInteger();
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                final int n = i;
                tasks.add(() -> {
                    int now = inFlight.incrementAndGet();
                    peak.accumulateAndGet(now, Math::max);
                    try { Thread.sleep(50); return n * n; } finally { inFlight.decrementAndGet(); }
                });
            }
            System.out.println(runAll(tasks, 3, pool));
            System.out.println("peak concurrency = " + peak.get());

            List<Callable<Integer>> bad = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                final int n = i;
                bad.add(() -> {
                    if (n == 2) throw new IllegalStateException("task 2 failed");
                    Thread.sleep(100);
                    return n;
                });
            }
            try { runAll(bad, 2, pool); }
            catch (ExecutionException e) { System.out.println("failed fast: " + e.getCause().getMessage()); }
        } finally {
            pool.shutdownNow();
        }
    }
}
