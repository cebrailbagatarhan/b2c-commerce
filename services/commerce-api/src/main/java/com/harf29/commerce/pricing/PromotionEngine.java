package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Pure, deterministic evaluation of automatic promotions over cart lines (BigDecimal only, no I/O).
 *
 * <p>Rules are evaluated in document order: {@code priority} ascending, then {@code id} ascending.
 * A line is claimed by the first rule that gives it a discount; later rules only see unclaimed
 * lines, so a line never receives more than one promotion. All amounts are gross (KDV dahil) TRY
 * rounded HALF_UP to kuruş; a line discount can never exceed the line gross, so no line goes below
 * zero. The optional per-order cap scales the rule's line discounts down proportionally.
 */
public final class PromotionEngine {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int SCALE = 2;

    private PromotionEngine() {}

    public enum Type { PERCENT_OFF, THRESHOLD_FIXED, BUY_X_PAY_Y }

    public record Rule(
        long id,
        String name,
        Type type,
        String targetScope,
        Set<String> targetKeys,
        BigDecimal percentOff,
        BigDecimal fixedOff,
        BigDecimal thresholdGross,
        Integer buyQuantity,
        Integer payQuantity,
        BigDecimal maxDiscount,
        boolean stackableWithCoupon,
        int priority
    ) {}

    public record Line(
        String productSlug,
        String brandSlug,
        Set<String> categorySlugs,
        BigDecimal unitGross,
        BigDecimal quantity,
        BigDecimal gross
    ) {}

    public record LineResult(Rule rule, BigDecimal discount) {}

    public record Applied(Rule rule, BigDecimal discount, List<Integer> lineIndexes) {}

    public record Result(List<LineResult> lines, List<Applied> applied) {
        public BigDecimal totalDiscount() {
            return applied.stream().map(Applied::discount).reduce(zero(), BigDecimal::add);
        }
    }

    public static Result evaluate(List<Rule> rules, List<Line> lines) {
        List<Rule> ordered = rules.stream()
            .sorted(Comparator.comparingInt(Rule::priority).thenComparingLong(Rule::id))
            .toList();
        boolean[] claimed = new boolean[lines.size()];
        Rule[] lineRule = new Rule[lines.size()];
        BigDecimal[] lineDiscount = new BigDecimal[lines.size()];
        for (int i = 0; i < lineDiscount.length; i++) lineDiscount[i] = zero();
        List<Applied> applied = new ArrayList<>();

        for (Rule rule : ordered) {
            List<Integer> eligible = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                if (!claimed[i] && matches(rule, lines.get(i))) eligible.add(i);
            }
            if (eligible.isEmpty()) continue;
            List<BigDecimal> raw = switch (rule.type()) {
                case PERCENT_OFF -> percentOff(rule, lines, eligible);
                case THRESHOLD_FIXED -> thresholdFixed(rule, lines, eligible);
                case BUY_X_PAY_Y -> buyXPayY(rule, lines, eligible);
            };
            raw = cap(rule, raw);
            BigDecimal total = zero();
            List<Integer> touched = new ArrayList<>();
            for (int k = 0; k < eligible.size(); k++) {
                BigDecimal amount = raw.get(k);
                if (amount.signum() <= 0) continue;
                int line = eligible.get(k);
                claimed[line] = true;
                lineRule[line] = rule;
                lineDiscount[line] = amount;
                total = total.add(amount);
                touched.add(line);
            }
            if (total.signum() > 0) applied.add(new Applied(rule, total, List.copyOf(touched)));
        }

        List<LineResult> results = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) results.add(new LineResult(lineRule[i], lineDiscount[i]));
        return new Result(List.copyOf(results), List.copyOf(applied));
    }

    static boolean matches(Rule rule, Line line) {
        return switch (rule.targetScope()) {
            case "ALL" -> true;
            case "CATEGORY" -> line.categorySlugs().stream().anyMatch(rule.targetKeys()::contains);
            case "BRAND" -> line.brandSlug() != null && rule.targetKeys().contains(line.brandSlug());
            case "PRODUCT" -> line.productSlug() != null && rule.targetKeys().contains(line.productSlug());
            default -> false;
        };
    }

    private static List<BigDecimal> percentOff(Rule rule, List<Line> lines, List<Integer> eligible) {
        BigDecimal gross = grossOf(lines, eligible);
        BigDecimal total = gross.multiply(rule.percentOff()).divide(HUNDRED, 8, RoundingMode.HALF_UP)
            .setScale(SCALE, RoundingMode.HALF_UP).min(gross);
        return DiscountApportioner.apportion(total, weights(lines, eligible));
    }

    private static List<BigDecimal> thresholdFixed(Rule rule, List<Line> lines, List<Integer> eligible) {
        BigDecimal gross = grossOf(lines, eligible);
        if (gross.compareTo(rule.thresholdGross()) < 0) return zeros(eligible.size());
        BigDecimal total = rule.fixedOff().setScale(SCALE, RoundingMode.HALF_UP).min(gross);
        return DiscountApportioner.apportion(total, weights(lines, eligible));
    }

    /** Cheapest units of the targeted set are free: every X units, (X - Y) of them cost nothing. */
    private static List<BigDecimal> buyXPayY(Rule rule, List<Line> lines, List<Integer> eligible) {
        List<BigDecimal> result = zeros(eligible.size());
        List<Integer> usable = new ArrayList<>();
        long units = 0;
        for (int k = 0; k < eligible.size(); k++) {
            BigDecimal quantity = lines.get(eligible.get(k)).quantity();
            // Fractional quantities (kg, metre) never take part in an X-for-Y offer.
            if (quantity.signum() > 0 && quantity.stripTrailingZeros().scale() <= 0) {
                usable.add(k);
                units += quantity.longValueExact();
            }
        }
        long freeUnits = (units / rule.buyQuantity()) * (rule.buyQuantity() - rule.payQuantity());
        if (freeUnits == 0) return result;
        usable.sort(Comparator
            .<Integer, BigDecimal>comparing(k -> lines.get(eligible.get(k)).unitGross())
            .thenComparingInt(k -> eligible.get(k)));
        for (int k : usable) {
            if (freeUnits == 0) break;
            Line line = lines.get(eligible.get(k));
            long free = Math.min(freeUnits, line.quantity().longValueExact());
            result.set(k, line.unitGross().multiply(BigDecimal.valueOf(free)).setScale(SCALE, RoundingMode.HALF_UP)
                .min(line.gross()));
            freeUnits -= free;
        }
        return result;
    }

    private static List<BigDecimal> cap(Rule rule, List<BigDecimal> raw) {
        BigDecimal total = raw.stream().reduce(zero(), BigDecimal::add);
        if (rule.maxDiscount() == null || total.compareTo(rule.maxDiscount()) <= 0) return raw;
        return DiscountApportioner.apportion(rule.maxDiscount().setScale(SCALE, RoundingMode.HALF_UP), raw);
    }

    private static BigDecimal grossOf(List<Line> lines, List<Integer> eligible) {
        return eligible.stream().map(i -> lines.get(i).gross()).reduce(zero(), BigDecimal::add);
    }

    private static List<BigDecimal> weights(List<Line> lines, List<Integer> eligible) {
        return eligible.stream().map(i -> lines.get(i).gross()).toList();
    }

    private static List<BigDecimal> zeros(int size) {
        List<BigDecimal> zeros = new ArrayList<>();
        for (int i = 0; i < size; i++) zeros.add(zero());
        return zeros;
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(SCALE);
    }
}
