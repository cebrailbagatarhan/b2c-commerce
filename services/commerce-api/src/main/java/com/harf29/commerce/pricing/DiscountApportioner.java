package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Splits a discount (kuruş precision) over weighted lines. Whole kuruş are allocated first
 * (rounded down), the leftover kuruş go to the lines with the largest fractional remainder, ties
 * broken by line order. Deterministic, never negative, always sums exactly to the total.
 */
final class DiscountApportioner {
    private static final int SCALE = 2;
    private static final BigDecimal CENT = new BigDecimal("0.01");

    private DiscountApportioner() {}

    static List<BigDecimal> apportion(BigDecimal total, List<BigDecimal> weights) {
        BigDecimal weightSum = weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        List<BigDecimal> shares = new ArrayList<>();
        BigDecimal zero = BigDecimal.ZERO.setScale(SCALE);
        if (total.signum() == 0 || weightSum.signum() == 0) {
            weights.forEach(weight -> shares.add(zero));
            return shares;
        }
        BigDecimal allocated = zero;
        List<Integer> remainderOrder = new ArrayList<>();
        for (int index = 0; index < weights.size(); index++) {
            BigDecimal weight = weights.get(index);
            BigDecimal share = weight.signum() == 0 ? zero
                : total.multiply(weight).divide(weightSum, SCALE, RoundingMode.DOWN);
            shares.add(share);
            allocated = allocated.add(share);
            if (weight.signum() > 0) remainderOrder.add(index);
        }
        remainderOrder.sort(Comparator.<Integer, BigDecimal>comparing(index ->
            total.multiply(weights.get(index)).subtract(shares.get(index).multiply(weightSum))
        ).reversed().thenComparingInt(Integer::intValue));
        int remainingCents = total.subtract(allocated).movePointRight(SCALE).intValueExact();
        for (int index = 0; index < remainingCents; index++) {
            int line = remainderOrder.get(index);
            shares.set(line, shares.get(line).add(CENT));
        }
        return shares;
    }
}
