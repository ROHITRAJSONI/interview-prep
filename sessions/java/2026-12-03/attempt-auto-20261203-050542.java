// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.stream.*;

public class Solution {
    record Txn(String id, String account, String category, double amount, String date) {}

    // Top-N accounts by total spend per category, ties broken by account name.
    static Map<String, List<String>> topSpenders(List<Txn> txns, int n) {
        Map<String, Map<String, Double>> totals = txns.stream()
            .collect(Collectors.groupingBy(Txn::category,
                Collectors.groupingBy(Txn::account, Collectors.summingDouble(Txn::amount))));
        Map<String, List<String>> result = new TreeMap<>();
        totals.forEach((cat, byAcc) -> result.put(cat,
            byAcc.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(n).map(Map.Entry::getKey).collect(Collectors.toList())));
        return result;
    }

    // First transaction id that is a duplicate (same account+amount+date), or empty.
    static Optional<String> firstDuplicate(List<Txn> txns) {
        Set<String> seen = new HashSet<>();
        return txns.stream()
            .filter(t -> !seen.add(t.account() + "|" + t.amount() + "|" + t.date()))
            .map(Txn::id).findFirst();
    }

    public static void main(String[] args) {
        List<Txn> t = List.of(
            new Txn("1", "A", "food", 50, "d1"), new Txn("2", "B", "food", 80, "d1"),
            new Txn("3", "A", "food", 40, "d2"), new Txn("4", "C", "fuel", 30, "d1"),
            new Txn("5", "B", "fuel", 20, "d2"), new Txn("6", "C", "fuel", 30, "d1"));
        System.out.println(topSpenders(t, 1));
        System.out.println(firstDuplicate(t));
    }
}
