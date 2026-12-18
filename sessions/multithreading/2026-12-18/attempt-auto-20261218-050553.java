// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/** Single-flight cache: concurrent requests for the same key share one load. */
public class Solution {

    static final class SingleFlightCache<K, V> {
        private final ConcurrentHashMap<K, CompletableFuture<V>> cache = new ConcurrentHashMap<>();
        private final Function<K, V> loader;

        SingleFlightCache(Function<K, V> loader) { this.loader = loader; }

        CompletableFuture<V> get(K key, Executor executor) {
            CompletableFuture<V> existing = cache.get(key);
            if (existing != null) return existing;

            CompletableFuture<V> mine = new CompletableFuture<>();
            existing = cache.putIfAbsent(key, mine);
            if (existing != null) return existing;      // lost the race, share winner's future

            // We are the single loader for this key.
            executor.execute(() -> {
                try {
                    mine.complete(loader.apply(key));
                } catch (Throwable t) {
                    cache.remove(key, mine);            // never cache failures
                    mine.completeExceptionally(t);
                }
            });
            return mine;
        }

        void invalidate(K key) { cache.remove(key); }
    }

    public static void main(String[] args) throws Exception {
        AtomicInteger loads = new AtomicInteger();
        SingleFlightCache<String, String> c = new SingleFlightCache<>(k -> {
            loads.incrementAndGet();
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "rate-for-" + k;
        });

        ExecutorService loaderPool = Executors.newFixedThreadPool(2);
        ExecutorService callers = Executors.newFixedThreadPool(50);
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<?>[] fs = new CompletableFuture<?>[50];
        for (int i = 0; i < 50; i++) {
            fs[i] = CompletableFuture.supplyAsync(() -> {
                try { start.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
                return c.get("USD-EUR", loaderPool).join();
            }, callers);
        }
        start.countDown();
        CompletableFuture.allOf(fs).get(5, TimeUnit.SECONDS);
        System.out.println("value=" + fs[0].get() + " loads=" + loads.get());

        // failure is not cached
        AtomicInteger n = new AtomicInteger();
        SingleFlightCache<String, String> flaky = new SingleFlightCache<>(k -> {
            if (n.incrementAndGet() == 1) throw new IllegalStateException("boom");
            return "ok";
        });
        try { flaky.get("k", loaderPool).join(); } catch (CompletionException e) {
            System.out.println("first failed: " + e.getCause().getMessage());
        }
        System.out.println("retry=" + flaky.get("k", loaderPool).join());
        loaderPool.shutdown(); callers.shutdown();
    }
}
