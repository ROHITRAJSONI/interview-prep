// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Thread-safe LRU cache with per-entry TTL. */
public class Solution {

    static final class TtlLruCache<K, V> {
        private record Entry<V>(V value, long expiresAtNanos) {}

        private final int capacity;
        private final long ttlNanos;
        private final LongSupplier clock;
        private final LinkedHashMap<K, Entry<V>> map;

        TtlLruCache(int capacity, long ttlNanos, LongSupplier clock) {
            if (capacity <= 0 || ttlNanos <= 0) throw new IllegalArgumentException("capacity and ttl must be > 0");
            this.capacity = capacity;
            this.ttlNanos = ttlNanos;
            this.clock = clock;
            // accessOrder=true: get() moves the entry to the tail (most recently used)
            this.map = new LinkedHashMap<>(16, 0.75f, true);
        }

        public synchronized Optional<V> get(K key) {
            Entry<V> e = map.get(key);
            if (e == null) return Optional.empty();
            if (clock.getAsLong() - e.expiresAtNanos() >= 0) { // overflow-safe comparison
                map.remove(key);
                return Optional.empty();
            }
            return Optional.of(e.value());
        }

        public synchronized void put(K key, V value) {
            long now = clock.getAsLong();
            map.put(key, new Entry<>(value, now + ttlNanos));
            if (map.size() > capacity) {
                evictExpired(now);
                if (map.size() > capacity) {
                    // head of the map is the least recently used
                    Iterator<K> it = map.keySet().iterator();
                    it.next();
                    it.remove();
                }
            }
        }

        private void evictExpired(long now) {
            map.values().removeIf(e -> now - e.expiresAtNanos() >= 0);
        }

        public synchronized int size() { return map.size(); }
    }

    public static void main(String[] args) {
        long[] now = {0};
        TtlLruCache<String, Integer> c = new TtlLruCache<>(2, 100, () -> now[0]);
        c.put("a", 1);
        c.put("b", 2);
        System.out.println(c.get("a"));      // Optional[1]  (a is now most recent)
        c.put("c", 3);                        // evicts b (LRU)
        System.out.println(c.get("b"));      // Optional.empty
        now[0] = 150;                         // everything expired
        System.out.println(c.get("a"));      // Optional.empty
        c.put("d", 4);
        System.out.println(c.get("d") + " size=" + c.size()); // Optional[4] size=2 (expired "c" is evicted lazily)
    }
}
