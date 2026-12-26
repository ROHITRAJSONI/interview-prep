// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.function.Consumer;

public class Solution {

    interface Step {
        String name();
        void execute(Map<String, Object> ctx) throws Exception;
        void compensate(Map<String, Object> ctx) throws Exception;
    }

    enum Status { COMPLETED, COMPENSATED, COMPENSATION_FAILED }

    record Result(Status status, List<String> log) {}

    static class SagaOrchestrator {
        private final List<Step> steps;
        private final int maxCompensationAttempts;

        SagaOrchestrator(List<Step> steps, int maxCompensationAttempts) {
            this.steps = List.copyOf(steps);
            this.maxCompensationAttempts = maxCompensationAttempts;
        }

        Result run(Map<String, Object> ctx) {
            List<String> log = new ArrayList<>();
            Deque<Step> done = new ArrayDeque<>();
            for (Step s : steps) {
                try {
                    s.execute(ctx);
                    done.push(s);
                    log.add("OK " + s.name());
                } catch (Exception e) {
                    log.add("FAIL " + s.name() + ": " + e.getMessage());
                    return compensate(done, ctx, log);
                }
            }
            return new Result(Status.COMPLETED, log);
        }

        private Result compensate(Deque<Step> done, Map<String, Object> ctx, List<String> log) {
            boolean allOk = true;
            while (!done.isEmpty()) { // reverse order of completion
                Step s = done.pop();
                boolean ok = false;
                for (int attempt = 1; attempt <= maxCompensationAttempts && !ok; attempt++) {
                    try {
                        s.compensate(ctx); // must be idempotent
                        ok = true;
                        log.add("UNDO " + s.name() + " (attempt " + attempt + ")");
                    } catch (Exception e) {
                        log.add("UNDO-FAIL " + s.name() + " (attempt " + attempt + ")");
                    }
                }
                if (!ok) allOk = false; // park for manual/async retry; keep undoing the rest
            }
            return new Result(allOk ? Status.COMPENSATED : Status.COMPENSATION_FAILED, log);
        }
    }

    static Step step(String name, Consumer<Map<String, Object>> exec, Consumer<Map<String, Object>> undo) {
        return new Step() {
            public String name() { return name; }
            public void execute(Map<String, Object> c) { exec.accept(c); }
            public void compensate(Map<String, Object> c) { undo.accept(c); }
        };
    }

    public static void main(String[] args) {
        Set<String> reserved = new HashSet<>();
        int[] flaky = {0};
        Step inventory = step("reserveInventory",
                c -> reserved.add((String) c.get("order")),
                c -> reserved.remove((String) c.get("order"))); // idempotent
        Step payment = step("chargePayment",
                c -> { throw new IllegalStateException("card declined"); },
                c -> { });
        Step shipping = step("scheduleShipping", c -> { }, c -> { });

        Result r = new SagaOrchestrator(List.of(inventory, payment, shipping), 3)
                .run(new HashMap<>(Map.of("order", "o-1")));
        System.out.println(r.status() + " " + r.log() + " reserved=" + reserved);

        Step flakyUndo = step("reserveInventory",
                c -> reserved.add("o-2"),
                c -> { if (flaky[0]++ < 1) throw new RuntimeException("timeout"); reserved.remove("o-2"); });
        Result r2 = new SagaOrchestrator(List.of(flakyUndo, payment), 3).run(new HashMap<>());
        System.out.println(r2.status() + " " + r2.log() + " reserved=" + reserved);

        Result r3 = new SagaOrchestrator(List.of(inventory, shipping), 3)
                .run(new HashMap<>(Map.of("order", "o-3")));
        System.out.println(r3.status() + " " + r3.log());
    }
}
