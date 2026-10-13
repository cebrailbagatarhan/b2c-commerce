package com.harf29.commerce.stockalert;

import com.harf29.commerce.account.AccountRateLimitService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer facing back-in-stock subscriptions. Only logged-in, e-mail-verified customers can
 * reach this (sessions of unverified accounts are never created). Sellable means the same thing
 * as on the storefront: active SKU of a published, active product with stock_quantity &gt; 0.
 */
@Service
public class StockAlertService {
    static final String RATE_SCOPE = "stock-alert";

    private final JdbcTemplate jdbc;
    private final StockAlertProperties properties;
    private final AccountRateLimitService rateLimits;

    public StockAlertService(
        JdbcTemplate jdbc,
        StockAlertProperties properties,
        AccountRateLimitService rateLimits
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.rateLimits = rateLimits;
    }

    @Transactional(readOnly = true)
    public List<StockAlertView> list(long accountId) {
        return jdbc.query("""
            select sub.id, s.sku_code, s.variant_key, p.name, p.slug, sub.created_at
            from stock_alert_subscriptions sub
            join catalog_skus s on s.id = sub.sku_id
            join catalog_products p on p.id = s.product_id
            where sub.account_id = ? and sub.status = 'ACTIVE'
            order by sub.created_at desc, sub.id desc
            """,
            (rs, rowNum) -> new StockAlertView(
                rs.getString("sku_code"),
                rs.getString("variant_key"),
                rs.getString("name"),
                rs.getString("slug"),
                rs.getObject("created_at", OffsetDateTime.class)
            ),
            accountId
        );
    }

    @Transactional
    public StockAlertView subscribe(long accountId, String skuCode) {
        rateLimits.consume(RATE_SCOPE, String.valueOf(accountId), properties.getMaxRequestsPerWindow());

        // Serialise per account so concurrent requests cannot exceed the cap.
        jdbc.query("select id from customer_accounts where id = ? for update",
            (rs, rowNum) -> rs.getLong(1), accountId);

        // FOR SHARE blocks a concurrent stock update until we commit, so a restock cannot slip
        // between the out-of-stock check and the insert without seeing this subscription.
        SkuRow sku = jdbc.query("""
            select s.id, s.sku_code, s.variant_key, s.is_active as sku_active, s.stock_quantity,
                   p.name, p.slug, p.is_active as product_active, p.publication_status,
                   (p.published_at is not null and p.published_at <= now()) as visible
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            where s.sku_code = ?
            for share of s
            """,
            (rs, rowNum) -> new SkuRow(
                rs.getLong("id"),
                rs.getString("sku_code"),
                rs.getString("variant_key"),
                rs.getBoolean("sku_active"),
                rs.getBigDecimal("stock_quantity"),
                rs.getString("name"),
                rs.getString("slug"),
                rs.getBoolean("product_active"),
                rs.getString("publication_status"),
                rs.getBoolean("visible")
            ),
            skuCode == null ? "" : skuCode.trim()
        ).stream().findFirst().orElseThrow(StockAlertService::notFound);

        if (!sku.productActive() || !"PUBLISHED".equals(sku.publicationStatus()) || !sku.visible()
            || !sku.skuActive()) {
            throw notFound();
        }

        List<OffsetDateTime> existing = jdbc.query("""
            select created_at from stock_alert_subscriptions
            where account_id = ? and sku_id = ? and status = 'ACTIVE'
            """,
            (rs, rowNum) -> rs.getObject("created_at", OffsetDateTime.class),
            accountId, sku.id());
        if (!existing.isEmpty()) {
            return view(sku, existing.getFirst());
        }

        if (sku.stock().compareTo(BigDecimal.ZERO) > 0) {
            throw new StockAlertException(HttpStatus.CONFLICT,
                "Bu ürün şu anda stokta; haber vermeye gerek yok.");
        }

        Integer active = jdbc.queryForObject("""
            select count(*) from stock_alert_subscriptions
            where account_id = ? and status = 'ACTIVE'
            """, Integer.class, accountId);
        if (active != null && active >= Math.max(1, properties.getMaxActivePerAccount())) {
            throw new StockAlertException(HttpStatus.CONFLICT,
                "En fazla " + properties.getMaxActivePerAccount()
                    + " ürün için stok haberi isteyebilirsin. Önce birini iptal et.");
        }

        OffsetDateTime createdAt = jdbc.queryForObject("""
            insert into stock_alert_subscriptions(account_id, sku_id)
            values (?, ?)
            returning created_at
            """, OffsetDateTime.class, accountId, sku.id());
        return view(sku, createdAt);
    }

    /** Idempotent: cancelling something that is not active (or not yours) is a no-op. */
    @Transactional
    public void cancel(long accountId, String skuCode) {
        rateLimits.consume(RATE_SCOPE, String.valueOf(accountId), properties.getMaxRequestsPerWindow());
        jdbc.update("""
            update stock_alert_subscriptions sub
            set status = 'CANCELLED', cancelled_at = now(), updated_at = now()
            from catalog_skus s
            where sub.sku_id = s.id
              and s.sku_code = ?
              and sub.account_id = ?
              and sub.status = 'ACTIVE'
            """, skuCode == null ? "" : skuCode.trim(), accountId);
    }

    private static StockAlertException notFound() {
        return new StockAlertException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
    }

    private static StockAlertView view(SkuRow sku, OffsetDateTime createdAt) {
        return new StockAlertView(sku.skuCode(), sku.variantKey(), sku.productName(), sku.slug(), createdAt);
    }

    public record StockAlertView(
        String skuCode,
        String variantKey,
        String productName,
        String productSlug,
        OffsetDateTime createdAt
    ) {}

    private record SkuRow(
        long id,
        String skuCode,
        String variantKey,
        boolean skuActive,
        BigDecimal stock,
        String productName,
        String slug,
        boolean productActive,
        String publicationStatus,
        boolean visible
    ) {}
}
