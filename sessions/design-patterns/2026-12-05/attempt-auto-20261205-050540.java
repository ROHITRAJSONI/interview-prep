// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class Solution {
    record Transfer(String id, String fromAccount, String toAccount, BigDecimal amount, String currency) {}

    record Rejection(String rule, String reason) {}

    /** Handler in the chain: returns a rejection or empty to pass to the next handler. */
    interface Rule {
        Optional<Rejection> check(Transfer t);
    }

    static final class PositiveAmountRule implements Rule {
        public Optional<Rejection> check(Transfer t) {
            return t.amount().signum() > 0 ? Optional.empty()
                    : Optional.of(new Rejection("POSITIVE_AMOUNT", "amount must be > 0"));
        }
    }

    static final class BlockedAccountRule implements Rule {
        private final Set<String> blocked;
        BlockedAccountRule(Set<String> blocked) { this.blocked = Set.copyOf(blocked); }
        public Optional<Rejection> check(Transfer t) {
            return blocked.contains(t.fromAccount()) || blocked.contains(t.toAccount())
                    ? Optional.of(new Rejection("BLOCKED_ACCOUNT", "account is blocked"))
                    : Optional.empty();
        }
    }

    static final class LimitRule implements Rule {
        private final BigDecimal limit;
        LimitRule(BigDecimal limit) { this.limit = limit; }
        public Optional<Rejection> check(Transfer t) {
            return t.amount().compareTo(limit) > 0
                    ? Optional.of(new Rejection("LIMIT", "exceeds single-transfer limit " + limit))
                    : Optional.empty();
        }
    }

    /** Immutable chain built via Builder; evaluates in order, short-circuits on first rejection. */
    static final class RuleChain {
        private final List<Rule> rules;
        private RuleChain(List<Rule> rules) { this.rules = List.copyOf(rules); }

        Optional<Rejection> validate(Transfer t) {
            for (Rule r : rules) {
                Optional<Rejection> res = r.check(t);
                if (res.isPresent()) return res;
            }
            return Optional.empty();
        }

        static Builder builder() { return new Builder(); }

        static final class Builder {
            private final List<Rule> rules = new ArrayList<>();
            Builder add(Rule r) { rules.add(java.util.Objects.requireNonNull(r)); return this; }
            RuleChain build() { return new RuleChain(rules); }
        }
    }

    public static void main(String[] args) {
        RuleChain chain = RuleChain.builder()
                .add(new PositiveAmountRule())
                .add(new BlockedAccountRule(Set.of("ACC-666")))
                .add(new LimitRule(new BigDecimal("10000")))
                .build();

        Transfer[] tests = {
            new Transfer("t1", "ACC-1", "ACC-2", new BigDecimal("500"), "USD"),
            new Transfer("t2", "ACC-1", "ACC-666", new BigDecimal("500"), "USD"),
            new Transfer("t3", "ACC-1", "ACC-2", new BigDecimal("50000"), "USD"),
            new Transfer("t4", "ACC-1", "ACC-2", new BigDecimal("-1"), "USD"),
        };
        for (Transfer t : tests) {
            System.out.println(t.id() + " -> " + chain.validate(t).map(Rejection::toString).orElse("APPROVED"));
        }
    }
}
