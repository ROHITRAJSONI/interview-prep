// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;

/**
 * Idempotent consumer with manual commits.
 * Broker, poll loop and offset store are abstracted so the logic can run without a cluster.
 */
public class Solution {

    record Rec(String topic, int partition, long offset, String key, String value) {}
    record TP(String topic, int partition) {}

    /** Stand-in for KafkaConsumer: poll() returns a batch, commit() stores next offsets. */
    interface Source {
        List<Rec> poll();
        void commit(Map<TP, Long> nextOffsets);
    }

    /** Durable dedupe store; in prod a DB table with unique key (messageId), written in the SAME tx as the effect. */
    interface Store {
        /** Atomically: if id unseen, apply effect and record id. Returns false if duplicate. */
        boolean applyOnce(String messageId, Runnable effect);
    }

    static class InMemoryStore implements Store {
        private final Set<String> seen = new HashSet<>();
        public boolean applyOnce(String id, Runnable effect) {
            if (seen.contains(id)) return false;
            effect.run();          // if this throws, id is NOT recorded
            seen.add(id);
            return true;
        }
    }

    static class IdempotentConsumer {
        private final Source source;
        private final Store store;
        private final Map<TP, Long> committed = new HashMap<>();
        int processed, skipped;

        IdempotentConsumer(Source s, Store st) { source = s; store = st; }

        /** One poll iteration. Commits only after the whole batch succeeded, per partition contiguous prefix. */
        void runOnce(java.util.function.Consumer<Rec> handler) {
            List<Rec> batch = source.poll();
            Map<TP, Long> toCommit = new HashMap<>();
            for (Rec r : batch) {
                String id = r.topic() + "-" + r.partition() + "-" + r.offset(); // or business id from payload
                try {
                    if (store.applyOnce(id, () -> handler.accept(r))) processed++; else skipped++;
                } catch (RuntimeException e) {
                    // stop: do not commit past a failed record; commit what succeeded before it
                    break;
                }
                toCommit.merge(new TP(r.topic(), r.partition()), r.offset() + 1, Math::max);
            }
            if (!toCommit.isEmpty()) {
                source.commit(toCommit);          // committed offset = last processed + 1
                committed.putAll(toCommit);
            }
        }
    }

    public static void main(String[] args) {
        List<Rec> log = List.of(
            new Rec("pay", 0, 0, "a", "debit 10"),
            new Rec("pay", 0, 1, "a", "debit 20"),
            new Rec("pay", 0, 2, "a", "debit 30"));
        int[] pos = {0};
        Map<TP, Long> brokerOffsets = new HashMap<>();
        Source src = new Source() {
            public List<Rec> poll() { return log.subList(pos[0], log.size()); }
            public void commit(Map<TP, Long> n) { brokerOffsets.putAll(n); }
        };
        Store store = new InMemoryStore();
        IdempotentConsumer c = new IdempotentConsumer(src, store);
        int[] fail = {1};
        java.util.function.Consumer<Rec> handler = r -> {
            if (r.offset() == 1 && fail[0]-- > 0) throw new IllegalStateException("boom");
            System.out.println("apply " + r.value());
        };
        c.runOnce(handler);   // applies offset 0, fails on 1, commits 1
        System.out.println("committed=" + brokerOffsets);
        pos[0] = brokerOffsets.get(new TP("pay", 0)).intValue();
        c.runOnce(handler);   // retries 1, 2
        System.out.println("committed=" + brokerOffsets);
        pos[0] = 0;           // simulate redelivery after crash before commit
        c.runOnce(handler);   // all duplicates
        System.out.println("processed=" + c.processed + " skipped=" + c.skipped);
    }
}
