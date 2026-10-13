package com.harf29.commerce.pricing;

import com.harf29.commerce.pricing.CatalogPriceRepository.SkuPrice;
import com.harf29.commerce.pricing.CouponRepository.Coupon;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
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

    public PricingService(
        CatalogPriceRepository catalog,
        CouponRepository coupons,
        PricingProperties properties
    ) {
        this.catalog = catalog;
        this.coupons = coupons;
        this.properties = properties;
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

        Coupon coupon = CouponRepository.normalize(couponCode) == null
            ? null
            : coupons.findEligible(couponCode)
                .orElseThrow(() -> new InvalidCouponException("Kupon geçersiz veya süresi dolmuş."));

        List<Boolean> eligibleLines = new ArrayList<>();
        BigDecimal eligibleGross = money(BigDecimal.ZERO);
        for (RawLine raw : rawLines) {
            boolean eligible = coupon == null
                || catalog.matchesTarget(raw.sku(), coupon.targetScope(), coupon.targetKey());
            eligibleLines.add(eligible);
            if (eligible) {
                eligibleGross = money(eligibleGross.add(raw.gross()));
            }
        }
        if (coupon != null && eligibleGross.signum() == 0) {
            throw new InvalidCouponException("Kupon bu sepetteki ürünlerde geçerli değil.");
        }

        BigDecimal discount = couponDiscount(coupon, eligibleGross);
        BigDecimal merchandiseAfterDiscount = money(merchandiseGross.subtract(discount));
        BigDecimal shippingGross = merchandiseAfterDiscount.compareTo(properties.getFreeShippingThreshold()) >= 0
            ? money(BigDecimal.ZERO)
            : money(properties.getShippingGross());

        List<QuoteLine> lines = allocate(rawLines, eligibleLines, eligibleGross, discount);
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

        return new Quote(
            "TRY",
            lines,
            merchandiseGross,
            discount,
            shippingGross,
            netTotal,
            vatTotal,
            grandTotal,
            coupon == null ? null : coupon.code()
        );
    }

    public boolean releaseCoupon(String redemptionKey) {
        return coupons.release(redemptionKey);
    }

    public Coupon consumeCoupon(String couponCode, String redemptionKey) {
        return coupons.consume(couponCode, redemptionKey);
    }

    private List<QuoteLine> allocate(
        List<RawLine> rawLines,
        List<Boolean> eligibleLines,
        BigDecimal eligibleGross,
        BigDecimal discount
    ) {
        List<QuoteLine> result = new ArrayList<>();
        // Allocate whole cents first, then distribute the remaining cents by
        // largest fractional remainder. No line may receive a negative discount.
        List<BigDecimal> discounts = new ArrayList<>();
        List<Integer> remainderOrder = new ArrayList<>();
        BigDecimal allocated = money(BigDecimal.ZERO);
        for (int index = 0; index < rawLines.size(); index++) {
            BigDecimal share = discount.signum() == 0 || !eligibleLines.get(index) ? money(BigDecimal.ZERO)
                : discount.multiply(rawLines.get(index).gross())
                    .divide(eligibleGross, MONEY_SCALE, RoundingMode.DOWN);
            discounts.add(share);
            allocated = allocated.add(share);
            if (eligibleLines.get(index)) remainderOrder.add(index);
        }
        remainderOrder.sort(Comparator.<Integer, BigDecimal>comparing(index ->
            discount.multiply(rawLines.get(index).gross())
                .subtract(discounts.get(index).multiply(eligibleGross))
        ).reversed().thenComparingInt(Integer::intValue));
        int remainingCents = discount.subtract(allocated).movePointRight(MONEY_SCALE).intValueExact();
        for (int index = 0; index < remainingCents; index++) {
            int line = remainderOrder.get(index);
            discounts.set(line, discounts.get(line).add(new BigDecimal("0.01")));
        }

        for (int index = 0; index < rawLines.size(); index++) {
            RawLine raw = rawLines.get(index);
            BigDecimal lineDiscount = discounts.get(index);
            BigDecimal discountedGross = money(raw.gross().subtract(lineDiscount));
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
                discountedGross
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
        BigDecimal gross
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
        String couponCode
    ) {}
}
