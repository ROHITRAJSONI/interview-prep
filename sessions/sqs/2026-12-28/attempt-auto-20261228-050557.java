// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Group-ordered batch processor for an SQS FIFO consumer.
 * Messages of different MessageGroupIds run in parallel; messages of the same group
 * run strictly in order. If one message in a group fails, the rest of that group's
 * messages in the batch are NOT processed (they must be retried in order) and all
 * of them are reported as failed so the caller leaves them on the queue.
 */
public class Solution {

    record Msg(String id, String groupId, String body) {}

    record Result(List<String> succeeded, List<String> failed) {}

    static Result processBatch(List<Msg> batch, Consumer<Msg> handler, ExecutorService pool)
            throws InterruptedException {
        // LinkedHashMap keeps first-seen group order; inner lists keep receive order.
        Map<String, List<Msg>> byGroup = new LinkedHashMap<>();
        for (Msg m : batch) byGroup.computeIfAbsent(m.groupId(), g -> new ArrayList<>()).add(m);

        Set<String> ok = ConcurrentHashMap.newKeySet();
        Set<String> bad = ConcurrentHashMap.newKeySet();
        CountDownLatch done = new CountDownLatch(byGroup.size());

        for (List<Msg> group : byGroup.values()) {
            pool.submit(() -> {
                try {
                    boolean broken = false;
                    for (Msg m : group) {
                        if (broken) { bad.add(m.id()); continue; }
                        try {
                            handler.accept(m);
                            ok.add(m.id());
                        } catch (RuntimeException e) {
                            broken = true;
                            bad.add(m.id());
                        }
                    }
                } finally {
                    done.countDown();
                }
            });
        }
        done.await();

        // Report in original batch order for determinism.
        List<String> succeeded = new ArrayList<>(), failed = new ArrayList<>();
        for (Msg m : batch) (ok.contains(m.id()) ? succeeded : failed).add(m.id());
        return new Result(succeeded, failed);
    }

    public static void main(String[] args) throws Exception {
        List<Msg> batch = List.of(
                new Msg("1", "acctA", "debit 10"),
                new Msg("2", "acctB", "credit 5"),
                new Msg("3", "acctA", "debit 20"),   // fails
                new Msg("4", "acctA", "credit 7"),   // must be skipped (same group as 3)
                new Msg("5", "acctB", "debit 1"));

        Map<String, List<String>> seen = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Result r = processBatch(batch, m -> {
                if (m.id().equals("3")) throw new IllegalStateException("downstream down");
                seen.computeIfAbsent(m.groupId(), g -> new CopyOnWriteArrayList<>()).add(m.id());
            }, pool);
            System.out.println("succeeded=" + r.succeeded());
            System.out.println("failed=" + r.failed());
            System.out.println("acctA order=" + seen.get("acctA"));
            System.out.println("acctB order=" + seen.get("acctB"));
        } finally {
            pool.shutdown();
        }
    }
}
