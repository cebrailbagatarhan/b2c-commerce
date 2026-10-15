package com.harf29.commerce.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.harf29.commerce.payment.RefundAllocator;
import com.harf29.commerce.pricing.CatalogPriceRepository.SkuPrice;
import com.harf29.commerce.pricing.CouponRepository.Coupon;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLine;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import com.harf29.commerce.pricing.PromotionEngine.Rule;
import com.harf29.commerce.pricing.PromotionEngine.Type;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Promotion + coupon combination rules, VAT split and refund consistency without a database. */
class PromotionQuoteTests {
    private CatalogPriceRepository catalog;
    private CouponRepository coupons;
    private PromotionRepository promotions;
    private PricingService pricing;

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @BeforeEach
    void setUp() {
        catalog = mock(CatalogPriceRepository.class);
        coupons = mock(CouponRepository.class);
        promotions = mock(PromotionRepository.class);
        when(promotions.facets(org.mockito.ArgumentMatchers.anyLong()))
            .thenReturn(new PromotionRepository.Facets("marka", Set.of("kitap")));
        // The real PricingProperties: shipping 79.90 gross below 1500.00.
        pricing = new PricingService(catalog, coupons, new PricingProperties(), promotions);
        when(catalog.matchesTarget(any(), anyString(), any())).thenAnswer(call -> "ALL".equals(call.getArgument(1)));
    }

    private void sku(long id, String code, String price, String vat) {
        when(catalog.findSellableSku(code)).thenReturn(Optional.of(new SkuPrice(
            id, code, "urun-" + code.toLowerCase(), "Ürün " + code, d(price), d(vat), d("1000"))));
    }

    private void rules(Rule... rules) {
        when(promotions.findActive()).thenReturn(List.of(rules));
    }

    private static Rule percentOnCategory(long id, String pct, boolean stackable) {
        return new Rule(id, "%" + pct + " kitap indirimi", Type.PERCENT_OFF, "CATEGORY", Set.of("kitap"),
            d(pct), null, null, null, null, null, stackable, 10);
    }

    private void coupon(String type, String value) {
        Coupon coupon = new Coupon(1, "KUPON", type, d(value), null, null, null, 0, "ALL", null, null);
        when(coupons.findEligible("KUPON")).thenReturn(Optional.of(coupon));
    }

    private static QuoteLineInput in(String code, String quantity) {
        return new QuoteLineInput(code, d(quantity));
    }

    @Test
    void withoutRulesTheQuoteIsUnchangedAndHasNoPromotion() {
        sku(1, "A", "100.00", "20");
        when(promotions.findActive()).thenReturn(List.of());
        Quote quote = pricing.quote(List.of(in("A", "2")), null);
        assertThat(quote.discount()).isEqualByComparingTo("0.00");
        assertThat(quote.promotionDiscount()).isEqualByComparingTo("0.00");
        assertThat(quote.promotions()).isEmpty();
        assertThat(quote.lines().getFirst().promotionId()).isNull();
        assertThat(quote.grandTotal()).isEqualByComparingTo("279.90");
    }

    @Test
    void promotionDiscountIsAppliedToGrossAndVatIsSplitFromTheDiscountedAmount() {
        sku(1, "A", "50.00", "10");
        rules(new Rule(5, "3 al 2 öde", Type.BUY_X_PAY_Y, "CATEGORY", Set.of("kitap"), null, null, null,
            3, 2, null, false, 1));
        Quote quote = pricing.quote(List.of(in("A", "3")), null);
        QuoteLine line = quote.lines().getFirst();
        assertThat(line.originalGross()).isEqualByComparingTo("150.00");
        assertThat(line.discount()).isEqualByComparingTo("50.00");
        assertThat(line.promotionDiscount()).isEqualByComparingTo("50.00");
        assertThat(line.promotionId()).isEqualTo(5L);
        assertThat(line.promotionName()).isEqualTo("3 al 2 öde");
        assertThat(line.gross()).isEqualByComparingTo("100.00");
        // 100.00 gross at 10% KDV -> net 90.91, vat 9.09 (same convention as coupons)
        assertThat(line.net()).isEqualByComparingTo("90.91");
        assertThat(line.vat()).isEqualByComparingTo("9.09");
        assertThat(quote.promotions()).hasSize(1);
        assertThat(quote.promotions().getFirst().discount()).isEqualByComparingTo("50.00");
        assertThat(quote.discount()).isEqualByComparingTo(quote.promotionDiscount().add(quote.couponDiscount()));
    }

    @Test
    void stackablePromotionLeavesItsPostPromotionAmountAsTheCouponBase() {
        sku(1, "A", "100.00", "20");
        rules(percentOnCategory(1, "10", true));
        coupon("PERCENT", "10");
        Quote quote = pricing.quote(List.of(in("A", "2")), "KUPON");
        // promotion 20.00 on 200.00, then coupon 10% of 180.00 = 18.00
        assertThat(quote.promotionDiscount()).isEqualByComparingTo("20.00");
        assertThat(quote.couponDiscount()).isEqualByComparingTo("18.00");
        assertThat(quote.discount()).isEqualByComparingTo("38.00");
        assertThat(quote.lines().getFirst().gross()).isEqualByComparingTo("162.00");
        assertThat(quote.lines().getFirst().net()).isEqualByComparingTo("135.00");
        assertThat(quote.lines().getFirst().vat()).isEqualByComparingTo("27.00");
        assertThat(quote.grandTotal()).isEqualByComparingTo("241.90");
    }

    @Test
    void nonStackablePromotionBlocksTheCouponOnItsOwnLines() {
        sku(1, "A", "100.00", "20");
        rules(percentOnCategory(1, "10", false));
        coupon("PERCENT", "10");
        assertThatThrownBy(() -> pricing.quote(List.of(in("A", "1")), "KUPON"))
            .isInstanceOf(InvalidCouponException.class)
            .hasMessageContaining("kampanyalı ürünlerle");
    }

    @Test
    void couponStillWorksOnLinesWithoutANonStackablePromotion() {
        sku(1, "A", "100.00", "20");
        sku(2, "B", "100.00", "20");
        // facets(1) is a kitap; facets(2) is not
        when(promotions.facets(1L)).thenReturn(new PromotionRepository.Facets("marka", Set.of("kitap")));
        when(promotions.facets(2L)).thenReturn(new PromotionRepository.Facets("marka", Set.of("oyuncak")));
        rules(percentOnCategory(1, "50", false));
        coupon("FIXED", "20.00");
        Quote quote = pricing.quote(List.of(in("A", "1"), in("B", "1")), "KUPON");
        QuoteLine a = quote.lines().get(0);
        QuoteLine b = quote.lines().get(1);
        assertThat(a.promotionDiscount()).isEqualByComparingTo("50.00");
        assertThat(a.discount()).isEqualByComparingTo("50.00");       // coupon share excluded
        assertThat(b.promotionDiscount()).isEqualByComparingTo("0.00");
        assertThat(b.discount()).isEqualByComparingTo("20.00");       // whole coupon lands on B
        assertThat(quote.promotionDiscount()).isEqualByComparingTo("50.00");
        assertThat(quote.couponDiscount()).isEqualByComparingTo("20.00");
        assertThat(quote.discount()).isEqualByComparingTo("70.00");
    }

    @Test
    void aFullyDiscountedStackableLineCannotCarryACoupon() {
        sku(1, "A", "100.00", "20");
        rules(percentOnCategory(1, "100", true));
        coupon("FIXED", "10.00");
        assertThatThrownBy(() -> pricing.quote(List.of(in("A", "1")), "KUPON"))
            .isInstanceOf(InvalidCouponException.class);
    }

    @Test
    void lineAndOrderNeverGoBelowZeroEvenWithAFullPromotion() {
        sku(1, "A", "100.00", "20");
        rules(percentOnCategory(1, "100", false));
        Quote quote = pricing.quote(List.of(in("A", "1")), null);
        assertThat(quote.lines().getFirst().gross()).isEqualByComparingTo("0.00");
        assertThat(quote.lines().getFirst().net()).isEqualByComparingTo("0.00");
        assertThat(quote.grandTotal().signum()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void freeShippingThresholdLooksAtTheAmountAfterPromotions() {
        sku(1, "A", "1600.00", "20");
        rules(percentOnCategory(1, "10", false));   // 1600 -> 1440 < 1500 => shipping charged
        Quote quote = pricing.quote(List.of(in("A", "1")), null);
        assertThat(quote.shippingGross()).isEqualByComparingTo("79.90");
        assertThat(quote.grandTotal()).isEqualByComparingTo("1519.90");
    }

    @Test
    void quoteTotalsAreInternallyConsistent() {
        sku(1, "A", "33.33", "20");
        sku(2, "B", "19.99", "10");
        rules(percentOnCategory(1, "12.5", true));
        coupon("FIXED", "7.77");
        Quote quote = pricing.quote(List.of(in("A", "3"), in("B", "2")), "KUPON");
        BigDecimal linesGross = quote.lines().stream().map(QuoteLine::gross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal lineDiscounts = quote.lines().stream().map(QuoteLine::discount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal linePromotions = quote.lines().stream().map(QuoteLine::promotionDiscount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(lineDiscounts).isEqualByComparingTo(quote.discount());
        assertThat(linePromotions).isEqualByComparingTo(quote.promotionDiscount());
        assertThat(quote.merchandiseGross().subtract(quote.discount())).isEqualByComparingTo(linesGross);
        assertThat(quote.grandTotal()).isEqualByComparingTo(linesGross.add(quote.shippingGross()));
    }

    @Test
    void refundOfAPromotionDiscountedLineIsProRataOfWhatWasPaidAndSumsExactly() {
        sku(1, "A", "33.33", "20");
        rules(percentOnCategory(1, "10", true));
        coupon("PERCENT", "5");
        Quote quote = pricing.quote(List.of(in("A", "3")), "KUPON");
        QuoteLine line = quote.lines().getFirst();
        BigDecimal paid = line.gross();   // what the customer actually paid for the line
        assertThat(paid).isLessThan(line.originalGross().subtract(line.promotionDiscount()));
        BigDecimal one = BigDecimal.ONE;
        BigDecimal first = RefundAllocator.lineAmount(paid, line.quantity(), BigDecimal.ZERO, BigDecimal.ZERO, one);
        BigDecimal second = RefundAllocator.lineAmount(paid, line.quantity(), one, first, one);
        BigDecimal third = RefundAllocator.lineAmount(paid, line.quantity(), new BigDecimal("2"), first.add(second), one);
        assertThat(first.add(second).add(third)).isEqualByComparingTo(paid);
        assertThat(first).isGreaterThan(BigDecimal.ZERO);
        // never refunds more than the discounted unit share plus one kuruş of rounding
        assertThat(first.subtract(paid.divide(new BigDecimal("3"), 2, java.math.RoundingMode.HALF_UP)).abs())
            .isLessThanOrEqualTo(new BigDecimal("0.01"));
    }

    @Test
    void buyXPayYFullLineRefundReturnsExactlyThePaidAmountNotTheOriginalPrice() {
        sku(1, "A", "50.00", "10");
        rules(new Rule(5, "3 al 2 öde", Type.BUY_X_PAY_Y, "CATEGORY", Set.of("kitap"), null, null, null,
            3, 2, null, false, 1));
        QuoteLine line = pricing.quote(List.of(in("A", "3")), null).lines().getFirst();
        BigDecimal all = RefundAllocator.lineAmount(line.gross(), line.quantity(), BigDecimal.ZERO,
            BigDecimal.ZERO, line.quantity());
        assertThat(all).isEqualByComparingTo("100.00");
    }
}
