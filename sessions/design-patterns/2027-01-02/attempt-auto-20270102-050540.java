// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class Solution {

    enum AccountType { STANDARD, PREMIUM, BUSINESS }

    record Transfer(AccountType type, String currency, BigDecimal amount, boolean international) {
        Transfer {
            Objects.requireNonNull(type);
            Objects.requireNonNull(currency);
            if (amount.signum() <= 0) throw new IllegalArgumentException("amount must be positive");
        }
    }

    /** Strategy: one fee rule per account type. */
    interface FeeStrategy {
        AccountType supports();
        BigDecimal fee(Transfer t);
    }

    static final class StandardFee implements FeeStrategy {
        public AccountType supports() { return AccountType.STANDARD; }
        public BigDecimal fee(Transfer t) {
            // 1% with a minimum of 2.00
            return t.amount().multiply(new BigDecimal("0.01")).max(new BigDecimal("2.00"));
        }
    }

    static final class PremiumFee implements FeeStrategy {
        public AccountType supports() { return AccountType.PREMIUM; }
        public BigDecimal fee(Transfer t) {
            // first 1000 free, 0.5% above that
            BigDecimal over = t.amount().subtract(new BigDecimal("1000")).max(BigDecimal.ZERO);
            return over.multiply(new BigDecimal("0.005"));
        }
    }

    static final class BusinessFee implements FeeStrategy {
        public AccountType supports() { return AccountType.BUSINESS; }
        public BigDecimal fee(Transfer t) {
            // tiered: 0.3% up to 10k, 0.2% on the remainder
            BigDecimal tier1 = t.amount().min(new BigDecimal("10000"));
            BigDecimal tier2 = t.amount().subtract(tier1);
            return tier1.multiply(new BigDecimal("0.003")).add(tier2.multiply(new BigDecimal("0.002")));
        }
    }

    /** Registry/factory: built once from all strategies, fails fast on duplicates or gaps. */
    static final class FeeCalculator {
        private final Map<AccountType, FeeStrategy> strategies = new EnumMap<>(AccountType.class);
        private final BigDecimal internationalSurcharge = new BigDecimal("15.00");

        FeeCalculator(List<FeeStrategy> all) {
            for (FeeStrategy s : all) {
                if (strategies.put(s.supports(), s) != null)
                    throw new IllegalStateException("Duplicate strategy for " + s.supports());
            }
            for (AccountType t : AccountType.values())
                if (!strategies.containsKey(t))
                    throw new IllegalStateException("No strategy for " + t);
        }

        BigDecimal calculate(Transfer t) {
            BigDecimal fee = strategies.get(t.type()).fee(t);
            if (t.international()) fee = fee.add(internationalSurcharge);
            return fee.setScale(2, RoundingMode.HALF_EVEN);
        }
    }

    public static void main(String[] args) {
        FeeCalculator calc = new FeeCalculator(List.of(new StandardFee(), new PremiumFee(), new BusinessFee()));
        check(calc.calculate(new Transfer(AccountType.STANDARD, "USD", new BigDecimal("100"), false)), "2.00");
        check(calc.calculate(new Transfer(AccountType.STANDARD, "USD", new BigDecimal("500"), false)), "5.00");
        check(calc.calculate(new Transfer(AccountType.PREMIUM, "USD", new BigDecimal("800"), false)), "0.00");
        check(calc.calculate(new Transfer(AccountType.PREMIUM, "USD", new BigDecimal("3000"), true)), "25.00");
        check(calc.calculate(new Transfer(AccountType.BUSINESS, "USD", new BigDecimal("25000"), false)), "60.00");
        try {
            new FeeCalculator(List.of(new StandardFee(), new StandardFee()));
            throw new AssertionError("expected failure");
        } catch (IllegalStateException e) {
            System.out.println("OK duplicate: " + e.getMessage());
        }
    }

    private static void check(BigDecimal actual, String expected) {
        if (actual.compareTo(new BigDecimal(expected)) != 0)
            throw new AssertionError("expected " + expected + " got " + actual);
        System.out.println("OK fee=" + actual);
    }
}
