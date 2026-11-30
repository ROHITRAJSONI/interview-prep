// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Simulated SQS queue + partial-batch-failure consumer with idempotency and DLQ. No AWS SDK needed. */
public class Solution {

    record Message(String id, String body, int receiveCount) {}

    /** Minimal in-memory SQS: visibility timeout, receiveCount, redrive to DLQ. */
    static class FakeQueue {
        private final Duration visibility;
        private final int maxReceiveCount;
        private final Map<String, String> bodies = new LinkedHashMap<>();
        private final Map<String, Integer> receives = new HashMap<>();
        private final Map<String, Long> invisibleUntil = new HashMap<>();
        final List<String> dlq = new ArrayList<>();
        private long now = 0; // virtual clock in ms

        FakeQueue(Duration visibility, int maxReceiveCount) {
            this.visibility = visibility;
            this.maxReceiveCount = maxReceiveCount;
        }
        void send(String id, String body) { bodies.put(id, body); }
        void advance(long ms) { now += ms; }

        List<Message> receive(int max) {
            List<Message> out = new ArrayList<>();
            for (var e : new ArrayList<>(bodies.entrySet())) {
                if (out.size() == max) break;
                if (invisibleUntil.getOrDefault(e.getKey(), 0L) > now) continue;
                int rc = receives.merge(e.getKey(), 1, Integer::sum);
                if (rc > maxReceiveCount) { // redrive policy
                    bodies.remove(e.getKey());
                    dlq.add(e.getValue());
                    continue;
                }
                invisibleUntil.put(e.getKey(), now + visibility.toMillis());
                out.add(new Message(e.getKey(), e.getValue(), rc));
            }
            return out;
        }
        void delete(String id) { bodies.remove(id); }
        int size() { return bodies.size(); }
    }

    /** Idempotent consumer: the "processed" store stands in for a DynamoDB conditional put / unique key. */
    static class BatchProcessor {
        private final Set<String> processed = ConcurrentHashMap.newKeySet();
        private final Consumer<Message> businessLogic;
        BatchProcessor(Consumer<Message> businessLogic) { this.businessLogic = businessLogic; }

        /** Returns ids that failed (the "batchItemFailures" of a Lambda response). */
        List<String> handle(List<Message> batch) {
            List<String> failures = new ArrayList<>();
            for (Message m : batch) {
                if (processed.contains(m.id())) continue;      // duplicate delivery: ack without redoing
                try {
                    businessLogic.accept(m);
                    processed.add(m.id());                     // record only after success
                } catch (Exception ex) {
                    failures.add(m.id());                      // only the failed ones are retried
                }
            }
            return failures;
        }
    }

    static void poll(FakeQueue q, BatchProcessor p) {
        List<Message> batch = q.receive(10);
        Set<String> failed = new HashSet<>(p.handle(batch));
        for (Message m : batch) if (!failed.contains(m.id())) q.delete(m.id());
    }

    public static void main(String[] args) {
        FakeQueue q = new FakeQueue(Duration.ofSeconds(30), 3);
        Map<String, Integer> sideEffects = new HashMap<>();
        BatchProcessor p = new BatchProcessor(m -> {
            if (m.body().contains("poison")) throw new IllegalStateException("bad payload");
            sideEffects.merge(m.id(), 1, Integer::sum);
        });
        q.send("1", "pay:100"); q.send("2", "poison"); q.send("3", "pay:300");

        for (int i = 0; i < 5; i++) { poll(q, p); q.advance(31_000); }

        System.out.println("side effects: " + new TreeMap<>(sideEffects)); // {1=1, 3=1}
        System.out.println("remaining: " + q.size());                      // 0
        System.out.println("dlq: " + q.dlq);                               // [poison]
        if (!sideEffects.equals(Map.of("1", 1, "3", 1)) || !q.dlq.equals(List.of("poison")))
            throw new AssertionError("unexpected result");
    }
}
