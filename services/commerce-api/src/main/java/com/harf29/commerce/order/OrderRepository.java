package com.harf29.commerce.order;

import com.harf29.commerce.pricing.PricingService.AppliedPromotion;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLine;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {
    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OrderRow> findByIdempotency(long accountId, String idempotencyKey) {
        return query("""
            select id, order_key, account_id, checkout_draft_id, idempotency_key, status,
                   currency, merchandise_gross, discount, shipping_gross, net_total,
                   vat_total, grand_total, coupon_code, shipping_method,
                   shipping_address_snapshot::text as shipping_address_snapshot,
                   billing_address_snapshot::text as billing_address_snapshot,
                   terms_version, terms_accepted_at, quote_fingerprint,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where account_id = ? and idempotency_key = ?
            """, accountId, idempotencyKey);
    }

    public Optional<OrderRow> findActiveByCheckout(long checkoutDraftId) {
        return query("""
            select id, order_key, account_id, checkout_draft_id, idempotency_key, status,
                   currency, merchandise_gross, discount, shipping_gross, net_total,
                   vat_total, grand_total, coupon_code, shipping_method,
                   shipping_address_snapshot::text as shipping_address_snapshot,
                   billing_address_snapshot::text as billing_address_snapshot,
                   terms_version, terms_accepted_at, quote_fingerprint,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where checkout_draft_id = ?
              and status in ('AWAITING_PAYMENT', 'PAID', 'PAYMENT_REVIEW')
            order by id desc
            limit 1
            """, checkoutDraftId);
    }

    public Optional<OrderRow> findOwned(long accountId, String orderKey) {
        return query("""
            select id, order_key, account_id, checkout_draft_id, idempotency_key, status,
                   currency, merchandise_gross, discount, shipping_gross, net_total,
                   vat_total, grand_total, coupon_code, shipping_method,
                   shipping_address_snapshot::text as shipping_address_snapshot,
                   billing_address_snapshot::text as billing_address_snapshot,
                   terms_version, terms_accepted_at, quote_fingerprint,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where account_id = ? and order_key = ?
            """, accountId, orderKey);
    }

    public OrderRow lock(long orderId) {
        return jdbc.queryForObject("""
            select id, order_key, account_id, checkout_draft_id, idempotency_key, status,
                   currency, merchandise_gross, discount, shipping_gross, net_total,
                   vat_total, grand_total, coupon_code, shipping_method,
                   shipping_address_snapshot::text as shipping_address_snapshot,
                   billing_address_snapshot::text as billing_address_snapshot,
                   terms_version, terms_accepted_at, quote_fingerprint,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where id = ?
            for update
            """, this::map, orderId);
    }

    public OrderRow insert(
        String orderKey,
        long accountId,
        long checkoutDraftId,
        String idempotencyKey,
        Quote quote,
        String couponCode,
        String shippingMethod,
        String shippingAddressJson,
        String billingAddressJson,
        String termsVersion,
        OffsetDateTime termsAcceptedAt,
        String quoteFingerprint,
        OffsetDateTime reservationExpiresAt
    ) {
        return jdbc.queryForObject("""
            insert into commerce_orders(
                order_key, account_id, checkout_draft_id, idempotency_key, status,
                currency, merchandise_gross, discount, shipping_gross, net_total,
                vat_total, grand_total, coupon_code, shipping_method,
                shipping_address_snapshot, billing_address_snapshot,
                terms_version, terms_accepted_at, quote_fingerprint,
                reservation_expires_at, promotion_discount
            )
            values (
                ?, ?, ?, ?, 'AWAITING_PAYMENT',
                ?, ?, ?, ?, ?, ?, ?, ?, ?,
                ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?
            )
            returning id, order_key, account_id, checkout_draft_id, idempotency_key, status,
                      currency, merchandise_gross, discount, shipping_gross, net_total,
                      vat_total, grand_total, coupon_code, shipping_method,
                      shipping_address_snapshot::text as shipping_address_snapshot,
                      billing_address_snapshot::text as billing_address_snapshot,
                      terms_version, terms_accepted_at, quote_fingerprint,
                      reservation_expires_at, paid_at, created_at, updated_at
            """,
            this::map,
            orderKey,
            accountId,
            checkoutDraftId,
            idempotencyKey,
            quote.currency(),
            quote.merchandiseGross(),
            quote.discount(),
            quote.shippingGross(),
            quote.netTotal(),
            quote.vatTotal(),
            quote.grandTotal(),
            emptyToNull(couponCode),
            shippingMethod,
            shippingAddressJson,
            billingAddressJson,
            termsVersion,
            termsAcceptedAt,
            quoteFingerprint,
            reservationExpiresAt,
            quote.promotionDiscount()
        );
    }

    /** Snapshot of the automatic promotions applied to the order (one row per promotion). */
    public void insertPromotions(long orderId, List<AppliedPromotion> applied) {
        for (AppliedPromotion promotion : applied) {
            jdbc.update("""
                insert into commerce_order_promotions(
                    order_id, promotion_id, promotion_name, promo_type, discount, stackable_with_coupon
                )
                values (?, ?, ?, ?, ?, ?)
                """,
                orderId,
                promotion.id(),
                promotion.name(),
                promotion.type(),
                promotion.discount(),
                promotion.stackableWithCoupon()
            );
        }
    }

    public void insertLine(long orderId, int lineNo, long skuId, QuoteLine line) {
        jdbc.update("""
            insert into commerce_order_lines(
                order_id, line_no, sku_id, sku_code, product_slug, product_name,
                quantity, unit_gross, vat_rate, original_gross, discount, net, vat, gross,
                sale_unit, package_quantity, promotion_id, promotion_name, promotion_discount
            )
            select ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, s.sale_unit, s.package_quantity, ?, ?, ?
            from catalog_skus s where s.id = ?
            """,
            orderId,
            lineNo,
            skuId,
            line.skuCode(),
            line.productSlug(),
            line.productName(),
            line.quantity(),
            line.unitGross(),
            line.vatRate(),
            line.originalGross(),
            line.discount(),
            line.net(),
            line.vat(),
            line.gross(),
            line.promotionId(),
            line.promotionName(),
            line.promotionDiscount(),
            skuId
        );
    }

    public List<OrderLineRow> lines(long orderId) {
        return jdbc.query("""
            select order_id, line_no, sku_id, sku_code, product_slug, product_name,
                   quantity, unit_gross, vat_rate, original_gross, discount, net, vat, gross,
                   sale_unit, package_quantity
            from commerce_order_lines
            where order_id = ?
            order by line_no
            """,
            (rs, rowNum) -> new OrderLineRow(
                rs.getLong("order_id"),
                rs.getInt("line_no"),
                rs.getLong("sku_id"),
                rs.getString("sku_code"),
                rs.getString("product_slug"),
                rs.getString("product_name"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("unit_gross"),
                rs.getBigDecimal("vat_rate"),
                rs.getBigDecimal("original_gross"),
                rs.getBigDecimal("discount"),
                rs.getBigDecimal("net"),
                rs.getBigDecimal("vat"),
                rs.getBigDecimal("gross"),
                rs.getString("sale_unit"),
                rs.getBigDecimal("package_quantity")
            ),
            orderId
        );
    }

    public List<Long> claimExpiredAwaitingPayment(OffsetDateTime now, int limit) {
        return jdbc.query("""
            select id
            from commerce_orders
            where status = 'AWAITING_PAYMENT'
              and reservation_expires_at <= ?
            order by reservation_expires_at, id
            for update skip locked
            limit ?
            """, (rs, rowNum) -> rs.getLong(1), now, Math.max(1, limit));
    }

    public void markPaid(long orderId, OffsetDateTime paidAt) {
        jdbc.update("""
            update commerce_orders
            set status = 'PAID', paid_at = ?, updated_at = now()
            where id = ? and status = 'AWAITING_PAYMENT'
            """, paidAt, orderId);
    }

    public void markExpired(long orderId) {
        jdbc.update("""
            update commerce_orders
            set status = 'EXPIRED', updated_at = now()
            where id = ? and status = 'AWAITING_PAYMENT'
            """, orderId);
    }

    /** Never downgrades PAID; returns false when the order was left untouched. */
    public boolean markPaymentReview(long orderId, OffsetDateTime paidAt) {
        return jdbc.update("""
            update commerce_orders
            set status = 'PAYMENT_REVIEW', paid_at = coalesce(paid_at, ?), updated_at = now()
            where id = ? and status in ('AWAITING_PAYMENT', 'EXPIRED', 'CANCELLED', 'PAYMENT_REVIEW')
            """, paidAt, orderId) > 0;
    }

    private Optional<OrderRow> query(String sql, Object... args) {
        return jdbc.query(sql, this::map, args).stream().findFirst();
    }

    private OrderRow map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OrderRow(
            rs.getLong("id"),
            rs.getString("order_key"),
            rs.getLong("account_id"),
            rs.getLong("checkout_draft_id"),
            rs.getString("idempotency_key"),
            rs.getString("status"),
            rs.getString("currency"),
            rs.getBigDecimal("merchandise_gross"),
            rs.getBigDecimal("discount"),
            rs.getBigDecimal("shipping_gross"),
            rs.getBigDecimal("net_total"),
            rs.getBigDecimal("vat_total"),
            rs.getBigDecimal("grand_total"),
            rs.getString("coupon_code"),
            rs.getString("shipping_method"),
            rs.getString("shipping_address_snapshot"),
            rs.getString("billing_address_snapshot"),
            rs.getString("terms_version"),
            rs.getObject("terms_accepted_at", OffsetDateTime.class),
            rs.getString("quote_fingerprint"),
            rs.getObject("reservation_expires_at", OffsetDateTime.class),
            rs.getObject("paid_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public record OrderRow(
        long id,
        String orderKey,
        long accountId,
        long checkoutDraftId,
        String idempotencyKey,
        String status,
        String currency,
        BigDecimal merchandiseGross,
        BigDecimal discount,
        BigDecimal shippingGross,
        BigDecimal netTotal,
        BigDecimal vatTotal,
        BigDecimal grandTotal,
        String couponCode,
        String shippingMethod,
        String shippingAddressSnapshot,
        String billingAddressSnapshot,
        String termsVersion,
        OffsetDateTime termsAcceptedAt,
        String quoteFingerprint,
        OffsetDateTime reservationExpiresAt,
        OffsetDateTime paidAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}

    public record OrderLineRow(
        long orderId,
        int lineNo,
        long skuId,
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
        /** Snapshot at order time; null for orders created before V42 (unit unknown). */
        String saleUnit,
        BigDecimal packageQuantity
    ) {}
}
