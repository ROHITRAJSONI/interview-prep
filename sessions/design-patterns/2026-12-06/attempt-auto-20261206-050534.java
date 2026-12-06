// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Command pattern with compensation: all-or-nothing batch of account operations. */
public class Solution {

    interface Command {
        void execute();
        void undo();
        String name();
    }

    static class InsufficientFundsException extends RuntimeException {
        InsufficientFundsException(String m) { super(m); }
    }

    static class Ledger {
        private final Map<String, BigDecimal> balances = new HashMap<>();
        Ledger put(String acc, String amt) { balances.put(acc, new BigDecimal(amt)); return this; }
        BigDecimal balance(String acc) { return balances.get(acc); }
        void debit(String acc, BigDecimal amt) {
            BigDecimal cur = balances.get(acc);
            if (cur == null) throw new IllegalArgumentException("Unknown account " + acc);
            if (cur.compareTo(amt) < 0) throw new InsufficientFundsException(acc + " has " + cur + ", needs " + amt);
            balances.put(acc, cur.subtract(amt));
        }
        void credit(String acc, BigDecimal amt) {
            if (!balances.containsKey(acc)) throw new IllegalArgumentException("Unknown account " + acc);
            balances.merge(acc, amt, BigDecimal::add);
        }
        @Override public String toString() { return new java.util.TreeMap<>(balances).toString(); }
    }

    static class Debit implements Command {
        private final Ledger l; private final String acc; private final BigDecimal amt;
        Debit(Ledger l, String acc, String amt) { this.l = l; this.acc = acc; this.amt = new BigDecimal(amt); }
        public void execute() { l.debit(acc, amt); }
        public void undo() { l.credit(acc, amt); }
        public String name() { return "Debit(" + acc + "," + amt + ")"; }
    }

    static class Credit implements Command {
        private final Ledger l; private final String acc; private final BigDecimal amt;
        Credit(Ledger l, String acc, String amt) { this.l = l; this.acc = acc; this.amt = new BigDecimal(amt); }
        public void execute() { l.credit(acc, amt); }
        public void undo() { l.debit(acc, amt); }
        public String name() { return "Credit(" + acc + "," + amt + ")"; }
    }

    /** Executes commands in order; on failure undoes the completed ones in reverse. */
    static class BatchExecutor {
        private final List<String> audit = new ArrayList<>();

        boolean run(List<Command> commands) {
            Deque<Command> done = new ArrayDeque<>();   // used as a stack
            for (Command c : commands) {
                try {
                    c.execute();
                    done.push(c);
                    audit.add("OK " + c.name());
                } catch (RuntimeException e) {
                    audit.add("FAIL " + c.name() + ": " + e.getMessage());
                    rollback(done);
                    return false;
                }
            }
            return true;
        }

        private void rollback(Deque<Command> done) {
            while (!done.isEmpty()) {
                Command c = done.pop();   // LIFO
                try {
                    c.undo();
                    audit.add("UNDO " + c.name());
                } catch (RuntimeException e) {
                    // keep going: compensate as much as possible, flag for manual repair
                    audit.add("UNDO-FAILED " + c.name() + ": " + e.getMessage());
                }
            }
        }
        List<String> audit() { return audit; }
    }

    public static void main(String[] args) {
        Ledger l = new Ledger().put("A", "100.00").put("B", "50.00").put("FEE", "0");
        BatchExecutor ex = new BatchExecutor();

        boolean ok = ex.run(List.of(new Debit(l, "A", "30.00"), new Credit(l, "B", "30.00"),
                new Credit(l, "FEE", "0.50")));
        System.out.println(ok + " " + l);

        ok = ex.run(List.of(new Debit(l, "A", "20.00"), new Credit(l, "B", "20.00"),
                new Debit(l, "FEE", "5.00"), new Credit(l, "A", "5.00")));
        System.out.println(ok + " " + l);
        ex.audit().forEach(System.out::println);
    }
}
