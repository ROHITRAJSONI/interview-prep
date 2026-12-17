// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class Solution {

    /**
     * Splits total across weights proportionally, in whole minor units (cents),
     * so that the parts always sum exactly to total (largest remainder method).
     */
    static List<BigDecimal> allocate(BigDecimal total, int[] weights, int scale) {
        if (weights.length == 0) throw new IllegalArgumentException("no weights");
        long sumW = 0;
        for (int w : weights) {
            if (w < 0) throw new IllegalArgumentException("negative weight");
            sumW += w;
        }
        if (sumW == 0) throw new IllegalArgumentException("weights sum to zero");

        BigDecimal unit = BigDecimal.ONE.movePointLeft(scale);
        long totalUnits = total.setScale(scale, RoundingMode.UNNECESSARY).movePointRight(scale).longValueExact();
        boolean negative = totalUnits < 0;
        long abs = Math.abs(totalUnits);

        long[] base = new long[weights.length];
        long[] rem = new long[weights.length];
        long assigned = 0;
        for (int i = 0; i < weights.length; i++) {
            long prod = Math.multiplyExact(abs, (long) weights[i]);
            base[i] = prod / sumW;
            rem[i] = prod % sumW;
            assigned += base[i];
        }
        long leftover = abs - assigned; // always < weights.length

        Integer[] order = new Integer[weights.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        // biggest remainder first; ties broken by lower index so the result is deterministic
        Arrays.sort(order, Comparator.<Integer>comparingLong(i -> -rem[i]).thenComparingInt(i -> i));
        for (int k = 0; k < leftover; k++) base[order[k]]++;

        List<BigDecimal> out = new ArrayList<>();
        for (long b : base) {
            out.add(unit.multiply(BigDecimal.valueOf(negative ? -b : b)).setScale(scale));
        }
        return out;
    }

    public static void main(String[] args) {
        List<BigDecimal> r = allocate(new BigDecimal("100.00"), new int[]{1, 1, 1}, 2);
        System.out.println(r); // [33.34, 33.33, 33.33]
        System.out.println(r.stream().reduce(BigDecimal.ZERO, BigDecimal::add)); // 100.00

        List<BigDecimal> fee = allocate(new BigDecimal("0.05"), new int[]{70, 20, 10}, 2);
        System.out.println(fee); // [0.04, 0.01, 0.00]

        List<BigDecimal> refund = allocate(new BigDecimal("-10.00"), new int[]{1, 2}, 2);
        System.out.println(refund); // [-3.33, -6.67]

        // JPY has 0 decimals
        System.out.println(allocate(new BigDecimal("1000"), new int[]{3, 3, 3}, 0)); // [334, 333, 333]
    }
}
