package com.harf29.commerce.pricing;

import com.harf29.commerce.pricing.CatalogPriceRepository.SkuPrice;
import com.harf29.commerce.pricing.CouponRepository.Coupon;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PricingService {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final int MONEY_SCALE = 2;

    private final CatalogPriceRepository catalog;
    private final CouponRepository coupons;
    private final PricingProperties properties;
    private final PromotionRepository promotions;

    public PricingService(
        CatalogPriceRepository catalog,
        CouponRepository coupons,
        PricingProperties properties,
        PromotionRepository promotions
    ) {
        this.catalog = catalog;
        this.coupons = coupons;
        this.properties = properties;
        this.promotions = promotions;
    }

    public Quote quote(List<QuoteLineInput> requested, String couponCode) {
        if (requested == null || requested.isEmpty()) {
            throw new PricingException("Sepet boş olamaz.");
        }
        if (requested.size() > 100) {
            throw new PricingException("Sepette en fazla 100 farklı ürün olabilir.");
        }

        List<RawLine> rawLines = new ArrayList<>();
        BigDecimal merchandiseGross = money(BigDecimal.ZERO);

        var skuCodes = new HashSet<String>();
        for (QuoteLineInput input : requested) {
            if (input == null || input.skuCode() == null || input.skuCode().isBlank()) {
                throw new PricingException("SKU kodu zorunludur.");
            }
            if (!skuCodes.add(input.skuCode().trim())) {
                throw new PricingException("Aynı SKU birden fazla satırda gönderilemez.");
            }
            BigDecimal quantity = quantity(input.quantity());
            SkuPrice sku = catalog.findSellableSku(input.skuCode().trim())
                .orElseThrow(() -> new PricingException("Ürün satışa açık değil: " + input.skuCode()));
            if (sku.stockQuantity().compareTo(quantity) < 0) {
                throw new PricingException("Yetersiz stok: " + sku.skuCode());
            }
            BigDecimal gross = money(sku.publicPrice().multiply(quantity));
            rawLines.add(new RawLine(sku, quantity, gross));
            merchandiseGross = money(merchandiseGross.add(gross));
        }

        // 1) Automatic promotions first, on the catalog price of every line.
        PromotionEngine.Result promo = applyPromotions(rawLines);

        // 2) Coupon on what is left. A line claimed by a promotion that is not stackable with
        //    coupons is excluded from the coupon base; stackable promotions leave their
        //    post-promotion amount as the coupon base.
        Coupon coupon = CouponRepository.normalize(couponCode) == null
            ? null
            : coupons.findEligible(couponCode)
                .orElseThrow(() -> new InvalidCouponException("Kupon geçersiz veya süresi dolmuş."));

        List<BigDecimal> couponBase = new ArrayList<>();
        boolean targetMatched = false;
        boolean blockedByPromotion = false;
        for (int index = 0; index < rawLines.size(); index++) {
            RawLine raw = rawLines.get(index);
            boolean matches = coupon != null
                && catalog.matchesTarget(raw.sku(), coupon.targetScope(), coupon.targetKey());
            PromotionEngine.LineResult lineResult = promo.lines().get(index);
            if (!matches) {
                couponBase.add(money(BigDecimal.ZERO));
                continue;
            }
            targetMatched = true;
            if (lineResult.rule() != null && !lineResult.rule().stackableWithCoupon()) {
                blockedByPromotion = true;
                couponBase.add(money(BigDecimal.ZERO));
            } else {
                couponBase.add(money(raw.gross().subtract(lineResult.discount())));
            }
        }
        BigDecimal eligibleBase = money(couponBase.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        if (coupon != null && eligibleBase.signum() == 0) {
            throw new InvalidCouponException(targetMatched && blockedByPromotion
                ? "Kupon, kampanyalı ürünlerle birlikte kullanılamaz."
                : "Kupon bu sepetteki ürünlerde geçerli değil.");
        }

        BigDecimal couponDiscount = couponDiscount(coupon, eligibleBase);
        List<BigDecimal> couponShares = DiscountApportioner.apportion(couponDiscount, couponBase);
        BigDecimal promotionDiscount = money(promo.totalDiscount());
        BigDecimal discount = money(promotionDiscount.add(couponDiscount));
        BigDecimal merchandiseAfterDiscount = money(merchandiseGross.subtract(discount));
        BigDecimal shippingGross = merchandiseAfterDiscount.compareTo(properties.getFreeShippingThreshold()) >= 0
            ? money(BigDecimal.ZERO)
            : money(properties.getShippingGross());

        List<QuoteLine> lines = buildLines(rawLines, promo, couponShares);
        TaxPart shippingTax = splitTax(shippingGross, properties.getShippingVatRate());

        BigDecimal merchandiseNet = money(lines.stream()
            .map(QuoteLine::net)
            .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal merchandiseVat = money(lines.stream()
            .map(QuoteLine::vat)
            .reduce(BigDecimal.ZERO, BigDecimal::add));

        BigDecimal netTotal = money(merchandiseNet.add(shippingTax.net()));
        BigDecimal vatTotal = money(merchandiseVat.add(shippingTax.vat()));
        BigDecimal grandTotal = money(merchandiseAfterDiscount.add(shippingGross));

        List<AppliedPromotion> appliedPromotions = promo.applied().stream()
            .map(applied -> new AppliedPromotion(
                applied.rule().id(),
                applied.rule().name(),
                applied.rule().type().name(),
                money(applied.discount()),
                applied.rule().stackableWithCoupon()
            ))
            .toList();

        return new Quote(
            "TRY",
            lines,
            merchandiseGross,
            discount,
            shippingGross,
            netTotal,
            vatTotal,
            grandTotal,
            coupon == null ? null : coupon.code(),
            promotionDiscount,
            money(couponDiscount),
            appliedPromotions
        );
    }

    private PromotionEngine.Result applyPromotions(List<RawLine> rawLines) {
        List<PromotionEngine.Rule> rules = promotions.findActive();
        boolean needsFacets = rules.stream().anyMatch(rule ->
            "CATEGORY".equals(rule.targetScope()) || "BRAND".equals(rule.targetScope()));
        List<PromotionEngine.Line> engineLines = new ArrayList<>();
        for (RawLine raw : rawLines) {
            PromotionRepository.Facets facets = needsFacets
                ? promotions.facets(raw.sku().skuId())
                : new PromotionRepository.Facets(null, java.util.Set.of());
            engineLines.add(new PromotionEngine.Line(
                raw.sku().productSlug(),
                facets.brandSlug(),
                facets.categorySlugs(),
                money(raw.sku().publicPrice()),
                raw.quantity(),
                raw.gross()
            ));
        }
        return PromotionEngine.evaluate(rules, engineLines);
    }

    public boolean releaseCoupon(String redemptionKey) {
        return coupons.release(redemptionKey);
    }

    public Coupon consumeCoupon(String couponCode, String redemptionKey) {
        return coupons.consume(couponCode, redemptionKey);
    }

    private List<QuoteLine> buildLines(
        List<RawLine> rawLines,
        PromotionEngine.Result promo,
        List<BigDecimal> couponShares
    ) {
        List<QuoteLine> result = new ArrayList<>();
        for (int index = 0; index < rawLines.size(); index++) {
            RawLine raw = rawLines.get(index);
            PromotionEngine.LineResult promoLine = promo.lines().get(index);
            BigDecimal promotionPart = money(promoLine.discount());
            BigDecimal lineDiscount = money(promotionPart.add(couponShares.get(index)));
            BigDecimal discountedGross = money(raw.gross().subtract(lineDiscount));
            if (discountedGross.signum() < 0) {
                throw new PricingException("İndirim satır tutarını aşamaz.");
            }
            TaxPart tax = splitTax(discountedGross, raw.sku().vatRate());
            result.add(new QuoteLine(
                raw.sku().skuCode(),
                raw.sku().productSlug(),
                raw.sku().productName(),
                raw.quantity(),
                money(raw.sku().publicPrice()),
                raw.sku().vatRate().setScale(2, RoundingMode.HALF_UP),
                raw.gross(),
                lineDiscount,
                tax.net(),
                tax.vat(),
                discountedGross,
                promotionPart,
                promoLine.rule() == null ? null : promoLine.rule().id(),
                promoLine.rule() == null ? null : promoLine.rule().name()
            ));
        }
        return List.copyOf(result);
    }

    private BigDecimal couponDiscount(Coupon coupon, BigDecimal subtotal) {
        if (coupon == null || subtotal.signum() == 0) return money(BigDecimal.ZERO);
        BigDecimal value;
        if ("PERCENT".equals(coupon.discountType())) {
            if (coupon.discountValue().compareTo(HUNDRED) > 0) {
                throw new PricingException("Yüzde kupon değeri 100'ü aşamaz.");
            }
            value = subtotal.multiply(coupon.discountValue()).divide(HUNDRED, 8, RoundingMode.HALF_UP);
        } else if ("FIXED".equals(coupon.discountType())) {
            value = coupon.discountValue();
        } else {
            throw new PricingException("Bilinmeyen kupon tipi.");
        }
        return money(value.min(subtotal));
    }

    private TaxPart splitTax(BigDecimal gross, BigDecimal rate) {
        if (gross.signum() == 0) return new TaxPart(money(BigDecimal.ZERO), money(BigDecimal.ZERO));
        BigDecimal divisor = ONE.add(rate.divide(HUNDRED, 8, RoundingMode.HALF_UP));
        BigDecimal net = money(gross.divide(divisor, 8, RoundingMode.HALF_UP));
        return new TaxPart(net, money(gross.subtract(net)));
    }

    private BigDecimal quantity(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new PricingException("Adet sıfırdan büyük olmalıdır.");
        }
        if (quantity.scale() > 3 || quantity.compareTo(new BigDecimal("9999")) > 0) {
            throw new PricingException("Geçersiz adet.");
        }
        return quantity.stripTrailingZeros();
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private record RawLine(SkuPrice sku, BigDecimal quantity, BigDecimal gross) {}
    private record TaxPart(BigDecimal net, BigDecimal vat) {}

    public record QuoteLineInput(String skuCode, BigDecimal quantity) {}

    public record QuoteLine(
        String skuCode,
        String productSlug,
        String productName,
        BigDecimal quantity,
        BigDecimal unitGross,
        BigDecimal vatRate,
        BigDecimal originalGross,
        BigDecimal discount,
        BigDecimal net,
        BigDecimal vat,
        BigDecimal gross,
        /** Part of {@code discount} that came from an automatic promotion; the rest is the coupon share. */
        BigDecimal promotionDiscount,
        Long promotionId,
        String promotionName
    ) {}

    public record AppliedPromotion(
        long id,
        String name,
        String type,
        BigDecimal discount,
        boolean stackableWithCoupon
    ) {}

    public record Quote(
        String currency,
        List<QuoteLine> lines,
        BigDecimal merchandiseGross,
        BigDecimal discount,
        BigDecimal shippingGross,
        BigDecimal netTotal,
        BigDecimal vatTotal,
        BigDecimal grandTotal,
        String couponCode,
        /** {@code discount} = promotionDiscount + couponDiscount. */
        BigDecimal promotionDiscount,
        BigDecimal couponDiscount,
        List<AppliedPromotion> promotions
    ) {}
}
