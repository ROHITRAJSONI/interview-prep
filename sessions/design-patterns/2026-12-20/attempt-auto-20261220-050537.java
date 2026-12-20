// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Composable loan-eligibility rules: Specification + Composite, with explanations. */
public class Solution {

    record Applicant(String id, int age, BigDecimal monthlyIncome, int creditScore,
                     BigDecimal existingDebt, boolean sanctioned) {}

    record Result(boolean satisfied, List<String> reasons) {
        static Result ok() { return new Result(true, List.of()); }
        static Result fail(String reason) { return new Result(false, List.of(reason)); }
    }

    interface Spec {
        Result check(Applicant a);

        default Spec and(Spec other) { return new AllOf(List.of(this, other)); }
        default Spec or(Spec other) { return new AnyOf(List.of(this, other)); }
        default Spec not(String label) { return new Not(this, label); }
    }

    /** Leaf specification built from a predicate and a failure message. */
    record Leaf(String failure, java.util.function.Predicate<Applicant> p) implements Spec {
        public Result check(Applicant a) { return p.test(a) ? Result.ok() : Result.fail(failure); }
    }

    /** Composite: all children must pass; ALL failures are collected (no short-circuit). */
    record AllOf(List<Spec> children) implements Spec {
        AllOf { children = List.copyOf(children); }
        public Result check(Applicant a) {
            List<String> reasons = new java.util.ArrayList<>();
            for (Spec s : children) reasons.addAll(s.check(a).reasons());
            return reasons.isEmpty() ? Result.ok() : new Result(false, List.copyOf(reasons));
        }
    }

    /** Composite: at least one child must pass; if none do, report every reason. */
    record AnyOf(List<Spec> children) implements Spec {
        AnyOf { children = List.copyOf(children); }
        public Result check(Applicant a) {
            List<String> reasons = new java.util.ArrayList<>();
            for (Spec s : children) {
                Result r = s.check(a);
                if (r.satisfied()) return Result.ok();
                reasons.addAll(r.reasons());
            }
            return new Result(false, List.copyOf(reasons));
        }
    }

    record Not(Spec inner, String label) implements Spec {
        public Result check(Applicant a) {
            return inner.check(a).satisfied() ? Result.fail(label) : Result.ok();
        }
    }

    // ---- rule factories ----
    static Spec minAge(int n) { return new Leaf("age below " + n, a -> a.age() >= n); }
    static Spec minScore(int n) { return new Leaf("credit score below " + n, a -> a.creditScore() >= n); }
    static Spec minIncome(String n) {
        BigDecimal min = new BigDecimal(n);
        return new Leaf("income below " + n, a -> a.monthlyIncome().compareTo(min) >= 0);
    }
    /** Debt-to-income: existingDebt must be at most ratio * monthlyIncome * 12. */
    static Spec maxDti(String ratio) {
        BigDecimal r = new BigDecimal(ratio);
        return new Leaf("debt-to-income above " + ratio, a ->
            a.existingDebt().compareTo(a.monthlyIncome().multiply(BigDecimal.valueOf(12)).multiply(r)) <= 0);
    }
    static Spec sanctioned() { return new Leaf("sanctioned", Applicant::sanctioned); }

    public static void main(String[] args) {
        Spec standard = minAge(21).and(minScore(650)).and(maxDti("0.4"));
        Spec premium = minScore(780).and(minIncome("10000"));
        Spec policy = new AllOf(List.of(
            sanctioned().not("applicant is sanctioned"),
            new AnyOf(List.of(standard, premium))));

        Map<String, Applicant> cases = new java.util.LinkedHashMap<>();
        cases.put("alice", new Applicant("alice", 35, new BigDecimal("5000"), 700, new BigDecimal("10000"), false));
        cases.put("bob", new Applicant("bob", 19, new BigDecimal("2000"), 600, new BigDecimal("50000"), false));
        cases.put("carol", new Applicant("carol", 19, new BigDecimal("12000"), 800, new BigDecimal("0"), false));
        cases.put("dave", new Applicant("dave", 40, new BigDecimal("12000"), 800, new BigDecimal("0"), true));

        cases.forEach((name, a) -> {
            Result r = policy.check(a);
            System.out.println(name + " -> " + (r.satisfied() ? "APPROVED" : "REJECTED " + r.reasons()));
        });
    }
}
