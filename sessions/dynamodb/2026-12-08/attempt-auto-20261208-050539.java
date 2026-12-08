// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.function.Predicate;

/**
 * Idempotent money transfer using DynamoDB single-table semantics.
 * The in-memory table mimics TransactWriteItems: all conditions are checked first,
 * then all writes are applied atomically (or none, TransactionCanceledException).
 */
public class Solution {

    static class TransactionCanceledException extends RuntimeException {
        final String reason;
        TransactionCanceledException(String reason) { super(reason); this.reason = reason; }
    }

    record Key(String pk, String sk) {}

    /** Minimal single-table store: Key -> attributes. */
    static class Table {
        private final Map<Key, Map<String, Object>> items = new HashMap<>();

        synchronized Map<String, Object> get(Key k) {
            Map<String, Object> m = items.get(k);
            return m == null ? null : new HashMap<>(m);
        }

        synchronized void put(Key k, Map<String, Object> attrs) { items.put(k, new HashMap<>(attrs)); }

        /** One transaction item: condition on current item + mutation producing the new item. */
        record Op(Key key, Predicate<Map<String, Object>> condition, String failMsg,
                  java.util.function.UnaryOperator<Map<String, Object>> mutation) {}

        synchronized void transactWrite(List<Op> ops) {
            Set<Key> seen = new HashSet<>();
            for (Op op : ops) {
                if (!seen.add(op.key())) throw new IllegalArgumentException("duplicate key in transaction");
            }
            for (Op op : ops) {
                if (!op.condition().test(items.get(op.key()))) throw new TransactionCanceledException(op.failMsg());
            }
            for (Op op : ops) {
                Map<String, Object> cur = items.get(op.key());
                items.put(op.key(), op.mutation().apply(cur == null ? new HashMap<>() : new HashMap<>(cur)));
            }
        }
    }

    enum Result { APPLIED, DUPLICATE, INSUFFICIENT_FUNDS }

    static class TransferService {
        private final Table table;
        TransferService(Table t) { this.table = t; }

        static Key account(String id) { return new Key("ACCT#" + id, "BALANCE"); }
        static Key idem(String requestId) { return new Key("IDEM#" + requestId, "TRANSFER"); }

        Result transfer(String requestId, String from, String to, long cents) {
            if (cents <= 0 || from.equals(to)) throw new IllegalArgumentException("bad transfer");
            List<Table.Op> ops = List.of(
                // 1. idempotency marker: attribute_not_exists(PK)
                new Table.Op(idem(requestId), cur -> cur == null, "DUPLICATE", m -> {
                    m.put("status", "DONE"); m.put("amount", cents); return m; }),
                // 2. debit: balance >= :amt
                new Table.Op(account(from),
                    cur -> cur != null && (long) cur.get("balance") >= cents, "INSUFFICIENT_FUNDS", m -> {
                        m.put("balance", (long) m.get("balance") - cents);
                        m.put("version", (long) m.get("version") + 1); return m; }),
                // 3. credit: account must exist
                new Table.Op(account(to), cur -> cur != null, "NO_DEST", m -> {
                    m.put("balance", (long) m.get("balance") + cents);
                    m.put("version", (long) m.get("version") + 1); return m; })
            );
            try {
                table.transactWrite(ops);
                return Result.APPLIED;
            } catch (TransactionCanceledException e) {
                return switch (e.reason) {
                    case "DUPLICATE" -> Result.DUPLICATE;
                    case "INSUFFICIENT_FUNDS" -> Result.INSUFFICIENT_FUNDS;
                    default -> throw e;
                };
            }
        }
    }

    static Table seeded() {
        Table t = new Table();
        t.put(TransferService.account("A"), new HashMap<>(Map.of("balance", 10_000L, "version", 0L)));
        t.put(TransferService.account("B"), new HashMap<>(Map.of("balance", 500L, "version", 0L)));
        return t;
    }

    public static void main(String[] args) throws Exception {
        Table t = seeded();
        TransferService svc = new TransferService(t);
        System.out.println(svc.transfer("req-1", "A", "B", 2_500));   // APPLIED
        System.out.println(svc.transfer("req-1", "A", "B", 2_500));   // DUPLICATE (retry, no double debit)
        System.out.println(svc.transfer("req-2", "B", "A", 99_999));  // INSUFFICIENT_FUNDS
        System.out.println(svc.transfer("req-2", "B", "A", 100));     // APPLIED (failed txn left no idem marker)
        System.out.println("A=" + t.get(TransferService.account("A")).get("balance")
                + " B=" + t.get(TransferService.account("B")).get("balance"));

        // concurrency: 50 threads retry the same requestId -> exactly one applies
        Table t2 = seeded();
        TransferService s2 = new TransferService(t2);
        List<Thread> ths = new ArrayList<>();
        int[] applied = {0};
        for (int i = 0; i < 50; i++) {
            Thread th = new Thread(() -> {
                if (s2.transfer("same", "A", "B", 1_000) == Result.APPLIED) synchronized (applied) { applied[0]++; }
            });
            ths.add(th); th.start();
        }
        for (Thread th : ths) th.join();
        System.out.println("applied=" + applied[0] + " A=" + t2.get(TransferService.account("A")).get("balance"));
    }
}
