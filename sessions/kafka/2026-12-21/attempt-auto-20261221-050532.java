// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.concurrent.*;

/**
 * Parallel consumer: per-key ordering, out-of-order completion, commit only contiguous offsets.
 * Kafka is abstracted away so the logic runs without a cluster.
 */
public class Solution {

    /** Tracks completed offsets for ONE partition and exposes the next safe offset to commit. */
    static final class OffsetTracker {
        private long nextToCommit;                       // all offsets < this are done
        private final TreeSet<Long> doneAhead = new TreeSet<>();

        OffsetTracker(long firstOffset) { this.nextToCommit = firstOffset; }

        synchronized void markDone(long offset) {
            if (offset < nextToCommit) return;           // duplicate completion
            doneAhead.add(offset);
            while (!doneAhead.isEmpty() && doneAhead.first() == nextToCommit) {
                doneAhead.pollFirst();
                nextToCommit++;
            }
        }

        /** Value to pass to commitSync: the offset of the next record to read. */
        synchronized long committable() { return nextToCommit; }
    }

    record Rec(int partition, long offset, String key, String value) {}

    static final class ParallelProcessor implements AutoCloseable {
        private final ExecutorService[] lanes;            // one single-thread lane per hash bucket
        private final Map<Integer, OffsetTracker> trackers = new ConcurrentHashMap<>();
        private final java.util.function.Consumer<Rec> handler;

        ParallelProcessor(int parallelism, java.util.function.Consumer<Rec> handler) {
            this.handler = handler;
            this.lanes = new ExecutorService[parallelism];
            for (int i = 0; i < parallelism; i++) lanes[i] = Executors.newSingleThreadExecutor();
        }

        void submit(Rec r) {
            OffsetTracker t = trackers.computeIfAbsent(r.partition(), p -> new OffsetTracker(r.offset()));
            // Same key (and partition) -> same lane -> processed in order.
            int lane = Math.floorMod(Objects.hash(r.partition(), r.key()), lanes.length);
            lanes[lane].execute(() -> {
                handler.accept(r);                        // on exception: offset NOT marked, commit stalls (retry/DLT in prod)
                t.markDone(r.offset());
            });
        }

        Map<Integer, Long> committable() {
            Map<Integer, Long> m = new TreeMap<>();
            trackers.forEach((p, t) -> m.put(p, t.committable()));
            return m;
        }

        @Override public void close() throws InterruptedException {
            for (ExecutorService e : lanes) { e.shutdown(); e.awaitTermination(5, TimeUnit.SECONDS); }
        }
    }

    public static void main(String[] args) throws Exception {
        // Tracker: offsets complete out of order, commit point only advances over a gap-free prefix.
        OffsetTracker t = new OffsetTracker(10);
        t.markDone(12); t.markDone(11);
        System.out.println(t.committable());              // 10 (offset 10 still running)
        t.markDone(10);
        System.out.println(t.committable());              // 13
        t.markDone(14);
        System.out.println(t.committable());              // 13 (13 missing)

        // End-to-end: per-key order preserved, all offsets eventually committable.
        ConcurrentHashMap<String, List<Long>> seen = new ConcurrentHashMap<>();
        try (ParallelProcessor p = new ParallelProcessor(4, r -> {
            if (r.offset() % 3 == 0) {                    // simulate slow records
                try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            seen.computeIfAbsent(r.key(), k -> Collections.synchronizedList(new ArrayList<>())).add(r.offset());
        })) {
            String[] keys = {"acct-A", "acct-B", "acct-C"};
            for (long o = 0; o < 30; o++) p.submit(new Rec(0, o, keys[(int) (o % 3)], "v" + o));
        } // close() waits for drain
        seen.forEach((k, v) -> {
            boolean sorted = v.equals(v.stream().sorted().toList());
            System.out.println(k + " ordered=" + sorted + " count=" + v.size());
        });
    }
}
