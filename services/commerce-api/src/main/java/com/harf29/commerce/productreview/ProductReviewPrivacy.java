package com.harf29.commerce.productreview;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** KVKK hooks for AccountPrivacyService: export of own reviews and erasure of the account link. */
public final class ProductReviewPrivacy {
    private ProductReviewPrivacy() {}

    public static List<Map<String, Object>> export(JdbcTemplate jdbc, long accountId) {
        return jdbc.queryForList("""
            select rv.review_key as "reviewKey", p.slug as "productSlug", p.name as "productName",
                   rv.rating, rv.title, rv.body as "text", rv.status, rv.reviewer_display as "displayedAs",
                   rv.moderation_reason as "moderationReason", rv.sku_code as "skuCode",
                   o.order_key as "orderKey", rv.created_at as "createdAt",
                   rv.reply_body as "storeReply", rv.replied_at as "repliedAt"
            from product_reviews rv
            join catalog_products p on p.id = rv.product_id
            join commerce_orders o on o.id = rv.order_id
            where rv.account_id = ? order by rv.created_at, rv.id
            """, accountId);
    }

    /**
     * Never-published reviews (pending/rejected) are personal data without a purpose and are
     * deleted. Published or hidden reviews stay for other shoppers but lose the account link and
     * show "Müşteri". The order line reference stays (orders are kept for legal retention).
     */
    public static void erase(JdbcTemplate jdbc, long accountId) {
        jdbc.update("delete from product_reviews where account_id = ? and status in ('PENDING', 'REJECTED')",
            accountId);
        jdbc.update("""
            update product_reviews set account_id = null, reviewer_display = ?
            where account_id = ?
            """, ProductReviewRules.ANONYMOUS_REVIEWER, accountId);
    }
}
