package com.harf29.commerce.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.pricing.PromotionEngine.Line;
import com.harf29.commerce.pricing.PromotionEngine.LineResult;
import com.harf29.commerce.pricing.PromotionEngine.Result;
import com.harf29.commerce.pricing.PromotionEngine.Rule;
import com.harf29.commerce.pricing.PromotionEngine.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Pure BigDecimal rule tests: no database, no Spring. */
class PromotionEngineTests {
    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static Line line(String slug, String category, String unit, String qty) {
        BigDecimal unitGross = d(unit);
        BigDecimal quantity = d(qty);
        return new Line(slug, "brand-" + slug, Set.of(category), unitGross, quantity,
            unitGross.multiply(quantity).setScale(2));
    }

    private static Rule percent(long id, int priority, String category, String pct, String cap, boolean stackable) {
        return new Rule(id, "Yüzde " + id, Type.PERCENT_OFF, "CATEGORY", Set.of(category), d(pct), null, null,
            null, null, cap == null ? null : d(cap), stackable, priority);
    }

    private static Rule threshold(long id, int priority, String threshold, String fixed) {
        return new Rule(id, "Eşik " + id, Type.THRESHOLD_FIXED, "ALL", Set.of(), null, d(fixed), d(threshold),
            null, null, null, false, priority);
    }

    private static Rule buyXPayY(long id, int priority, String product, int buy, int pay) {
        return new Rule(id, "Al öde " + id, Type.BUY_X_PAY_Y, "PRODUCT", Set.of(product), null, null, null,
            buy, pay, null, false, priority);
    }

    @Test
    void percentOffTouchesOnlyTargetedLines() {
        Result result = PromotionEngine.evaluate(List.of(percent(1, 10, "kitap", "15", null, false)),
            List.of(line("a", "kitap", "100.00", "1"), line("b", "oyuncak", "50.00", "1")));
        assertThat(result.lines().get(0).discount()).isEqualByComparingTo("15.00");
        assertThat(result.lines().get(1).discount()).isEqualByComparingTo("0.00");
        assertThat(result.lines().get(1).rule()).isNull();
        assertThat(result.applied()).hasSize(1);
        assertThat(result.totalDiscount()).isEqualByComparingTo("15.00");
    }

    @Test
    void percentRoundsHalfUpToKurus() {
        // 10.05 * 15% = 1.5075 -> 1.51 ; 10.03 * 15% = 1.5045 -> 1.50 ; 0.10 * 5% = 0.005 -> 0.01
        assertThat(single("10.05", "15")).isEqualByComparingTo("1.51");
        assertThat(single("10.03", "15")).isEqualByComparingTo("1.50");
        assertThat(single("0.10", "5")).isEqualByComparingTo("0.01");
    }

    private BigDecimal single(String unit, String pct) {
        return PromotionEngine.evaluate(List.of(percent(1, 1, "k", pct, null, false)),
            List.of(line("a", "k", unit, "1"))).totalDiscount();
    }

    @Test
    void hundredPercentNeverGoesBelowZero() {
        Result result = PromotionEngine.evaluate(List.of(percent(1, 1, "k", "100", null, false)),
            List.of(line("a", "k", "19.99", "3")));
        assertThat(result.lines().get(0).discount()).isEqualByComparingTo("59.97");
    }

    @Test
    void thresholdAppliesOnlyAtOrAboveSubtotalAndNeverExceedsIt() {
        Rule rule = threshold(1, 1, "200.00", "30.00");
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "199.99", "1"))).applied()).isEmpty();
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "200.00", "1"))).totalDiscount())
            .isEqualByComparingTo("30.00");
        Rule huge = threshold(2, 1, "1.00", "500.00");
        assertThat(PromotionEngine.evaluate(List.of(huge), List.of(line("a", "k", "20.00", "1"))).totalDiscount())
            .isEqualByComparingTo("20.00");
    }

    @Test
    void thresholdSplitsExactlyOverLinesWithoutLosingAKurus() {
        Rule rule = threshold(1, 1, "50.00", "10.00");
        Result result = PromotionEngine.evaluate(List.of(rule), List.of(
            line("a", "k", "33.33", "1"), line("b", "k", "33.33", "1"), line("c", "k", "33.33", "1")));
        List<BigDecimal> shares = result.lines().stream().map(LineResult::discount).toList();
        assertThat(shares).extracting(BigDecimal::toPlainString).containsExactly("3.34", "3.33", "3.33");
        assertThat(result.totalDiscount()).isEqualByComparingTo("10.00");
    }

    @Test
    void buyThreePayTwoMakesTheCheapestUnitFree() {
        Rule rule = buyXPayY(1, 1, "a", 3, 2);
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "50.00", "2"))).applied()).isEmpty();
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "50.00", "3"))).totalDiscount())
            .isEqualByComparingTo("50.00");
        // 5 units -> one group of 3 -> one free; 6 units -> two free
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "50.00", "5"))).totalDiscount())
            .isEqualByComparingTo("50.00");
        assertThat(PromotionEngine.evaluate(List.of(rule), List.of(line("a", "k", "50.00", "6"))).totalDiscount())
            .isEqualByComparingTo("100.00");
    }

    @Test
    void buyXPayYOverAProductSetFreesTheCheapestUnitsAcrossLines() {
        Rule rule = new Rule(1, "3 al 2 öde", Type.BUY_X_PAY_Y, "CATEGORY", Set.of("k"), null, null, null,
            3, 2, null, false, 1);
        // units: 2 x 20.00, 1 x 5.00, 1 x 12.50 -> 4 units -> 1 free = the 5.00 one
        Result result = PromotionEngine.evaluate(List.of(rule), List.of(
            line("a", "k", "20.00", "2"), line("b", "k", "5.00", "1"), line("c", "k", "12.50", "1")));
        assertThat(result.lines().get(0).discount()).isEqualByComparingTo("0.00");
        assertThat(result.lines().get(1).discount()).isEqualByComparingTo("5.00");
        assertThat(result.lines().get(2).discount()).isEqualByComparingTo("0.00");
    }

    @Test
    void buyXPayYIgnoresFractionalQuantities() {
        Rule rule = new Rule(1, "3 al 2 öde", Type.BUY_X_PAY_Y, "CATEGORY", Set.of("k"), null, null, null,
            3, 2, null, false, 1);
        Result result = PromotionEngine.evaluate(List.of(rule), List.of(
            line("a", "k", "10.00", "2.5"), line("b", "k", "10.00", "1")));
        assertThat(result.applied()).isEmpty();
    }

    @Test
    void perOrderCapScalesDiscountsProportionally() {
        Result result = PromotionEngine.evaluate(List.of(percent(1, 1, "k", "50", "30.00", false)),
            List.of(line("a", "k", "100.00", "1"), line("b", "k", "100.00", "1")));
        assertThat(result.totalDiscount()).isEqualByComparingTo("30.00");
        assertThat(result.lines().get(0).discount()).isEqualByComparingTo("15.00");
        assertThat(result.lines().get(1).discount()).isEqualByComparingTo("15.00");
    }

    @Test
    void capLargerThanDiscountChangesNothing() {
        Result result = PromotionEngine.evaluate(List.of(percent(1, 1, "k", "10", "999.00", false)),
            List.of(line("a", "k", "100.00", "1")));
        assertThat(result.totalDiscount()).isEqualByComparingTo("10.00");
    }

    @Test
    void aLineReceivesAtMostOnePromotionByPriorityThenId() {
        Rule low = percent(7, 5, "k", "10", null, false);
        Rule high = percent(3, 5, "k", "20", null, false);   // same priority, lower id wins
        Rule later = percent(1, 9, "k", "50", null, false);  // lower priority, never sees the line
        Result result = PromotionEngine.evaluate(List.of(later, low, high),
            List.of(line("a", "k", "100.00", "1")));
        assertThat(result.lines().get(0).rule().id()).isEqualTo(3);
        assertThat(result.totalDiscount()).isEqualByComparingTo("20.00");
        assertThat(result.applied()).hasSize(1);
    }

    @Test
    void laterRuleStillAppliesToLinesLeftUnclaimed() {
        Rule books = percent(1, 1, "kitap", "10", null, false);
        Rule cart = threshold(2, 2, "100.00", "25.00");
        Result result = PromotionEngine.evaluate(List.of(books, cart), List.of(
            line("a", "kitap", "80.00", "1"), line("b", "oyuncak", "120.00", "1")));
        assertThat(result.lines().get(0).rule().id()).isEqualTo(1);
        assertThat(result.lines().get(1).rule().id()).isEqualTo(2);
        // the threshold rule only sees the unclaimed 120.00 line
        assertThat(result.lines().get(1).discount()).isEqualByComparingTo("25.00");
    }

    @Test
    void unmetRuleDoesNotClaimLines() {
        Rule unmet = threshold(1, 1, "1000.00", "100.00");
        Rule books = percent(2, 2, "k", "10", null, false);
        Result result = PromotionEngine.evaluate(List.of(unmet, books), List.of(line("a", "k", "100.00", "1")));
        assertThat(result.lines().get(0).rule().id()).isEqualTo(2);
    }

    @Test
    void brandScopeMatchesOnlyTheBrand() {
        Rule brand = new Rule(1, "Marka", Type.PERCENT_OFF, "BRAND", Set.of("brand-a"), d("10"), null, null,
            null, null, null, false, 1);
        Result result = PromotionEngine.evaluate(List.of(brand), List.of(
            line("a", "k", "100.00", "1"), line("b", "k", "100.00", "1")));
        assertThat(result.lines().get(0).discount()).isEqualByComparingTo("10.00");
        assertThat(result.lines().get(1).discount()).isEqualByComparingTo("0.00");
    }

    @Test
    void evaluationIsIndependentOfRuleInputOrder() {
        List<Rule> rules = new ArrayList<>(List.of(
            percent(4, 3, "k", "12.5", "40.00", false), threshold(2, 1, "150.00", "17.77"),
            buyXPayY(9, 2, "c", 3, 2), percent(5, 3, "m", "7", null, true)));
        List<Line> lines = List.of(line("a", "k", "61.37", "2"), line("b", "m", "19.99", "3"),
            line("c", "n", "9.95", "7"));
        Result expected = PromotionEngine.evaluate(rules, lines);
        Random random = new Random(42);
        for (int i = 0; i < 20; i++) {
            Collections.shuffle(rules, random);
            Result again = PromotionEngine.evaluate(rules, lines);
            assertThat(again.lines().stream().map(LineResult::discount).toList())
                .isEqualTo(expected.lines().stream().map(LineResult::discount).toList());
        }
    }

    @Test
    void apportionedDiscountAlwaysSumsExactlyAndNeverExceedsAWeight() {
        Random random = new Random(7);
        for (int run = 0; run < 500; run++) {
            int size = 1 + random.nextInt(6);
            List<BigDecimal> weights = new ArrayList<>();
            BigDecimal sum = BigDecimal.ZERO;
            for (int i = 0; i < size; i++) {
                BigDecimal weight = BigDecimal.valueOf(random.nextInt(50_000), 2);
                weights.add(weight);
                sum = sum.add(weight);
            }
            if (sum.signum() == 0) continue;
            BigDecimal total = BigDecimal.valueOf(random.nextInt(sum.movePointRight(2).intValue() + 1), 2);
            List<BigDecimal> shares = DiscountApportioner.apportion(total, weights);
            assertThat(shares.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(total);
            for (int i = 0; i < size; i++) {
                assertThat(shares.get(i).signum()).isGreaterThanOrEqualTo(0);
                assertThat(shares.get(i)).isLessThanOrEqualTo(weights.get(i));
            }
        }
    }
}
