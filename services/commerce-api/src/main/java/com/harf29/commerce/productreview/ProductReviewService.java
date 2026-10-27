package com.harf29.commerce.productreview;

import com.harf29.commerce.account.AccountRateLimitService;
import com.harf29.commerce.brand.BrandProperties;
import com.harf29.commerce.productqa.ProductQaRules;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer facing side of product reviews: public list and summary of counted reviews, ratings for
 * product cards, "my reviews", "waiting for a review" and submitting. A review requires a PAID
 * order line that is delivered and not fully refunded; nothing trusts client-supplied account ids.
 *
 * <p>Counting policy (also encoded in the {@code product_reviews_counted} view): only PUBLISHED
 * reviews of PAID orders whose line has not been fully refunded count toward the average, the
 * count and the public list. Averages are computed here from integer sums with BigDecimal
 * (half-up, one decimal); nothing is stored.
 */
@Service
public class ProductReviewService {
    static final String RATE_SCOPE = "product-review";
    static final String RATE_SCOPE_IP = "product-review-ip";
    static final int MAX_PAGE_SIZE = 20;
    static final int MAX_RATING_SLUGS = 48;

    /** Quantity of the order line already covered by refunds that did not fail (alias {@code ol}). */
    static final String REFUNDED_QTY = """
        coalesce((select sum(prl.quantity) from payment_refund_lines prl
                  join payment_refunds pr on pr.id = prl.refund_id
                  where prl.order_id = ol.order_id and prl.line_no = ol.line_no
                    and (pr.status <> 'FAILED' or pr.needs_attention)), 0)
        """;

    private static final String VISIBLE_PRODUCT =
        "p.is_active = true and p.publication_status = 'PUBLISHED' and p.published_at <= now()";

    private final JdbcTemplate jdbc;
    private final ProductReviewProperties properties;
    private final AccountRateLimitService rateLimits;
    private final BrandProperties brand;

    public ProductReviewService(JdbcTemplate jdbc, ProductReviewProperties properties, AccountRateLimitService rateLimits,
                                BrandProperties brand) {
        this.brand = brand;
        this.jdbc = jdbc;
        this.properties = properties;
        this.rateLimits = rateLimits;
    }

    /** Counted reviews of a currently visible product (newest first) plus the summary; 404 otherwise. */
    @Transactional(readOnly = true)
    public PublicPage publicList(String slug, int page, int size) {
        long productId = visibleProductId(slug);
        int pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        int pageIndex = Math.max(0, page);
        Summary summary = summary(productId);
        List<PublicReview> items = jdbc.query("""
            select rv.review_key, rv.reviewer_display, rv.rating, rv.title, rv.body,
                   coalesce(rv.published_at, rv.created_at) as reviewed_at, rv.reply_body, rv.replied_at
            from product_reviews rv join product_reviews_counted c on c.review_id = rv.id
            where rv.product_id = ?
            order by coalesce(rv.published_at, rv.created_at) desc, rv.id desc
            limit ? offset ?
            """,
            (rs, n) -> new PublicReview(
                rs.getObject("review_key", UUID.class).toString(),
                rs.getString("reviewer_display"),
                rs.getInt("rating"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getObject("reviewed_at", OffsetDateTime.class),
                rs.getString("reply_body") == null ? null : new StoreReply(
                    brand.getBrandName(), rs.getString("reply_body"),
                    rs.getObject("replied_at", OffsetDateTime.class))),
            productId, pageSize, (long) pageIndex * pageSize);
        return new PublicPage(summary, items, pageIndex, pageSize, summary.count(),
            (long) (pageIndex + 1) * pageSize < summary.count());
    }

    /** Rating of up to 48 visible products at once; products without counted reviews are omitted. */
    @Transactional(readOnly = true)
    public List<ProductRating> ratings(List<String> slugs) {
        List<String> clean = slugs == null ? List.<String>of() : slugs.stream()
            .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct()
            .limit(MAX_RATING_SLUGS).toList();
        if (clean.isEmpty()) return List.of();
        String marks = String.join(",", clean.stream().map(s -> "?").toList());
        return jdbc.query("""
            select p.slug, count(*) as c, sum(c.rating) as s
            from product_reviews_counted c join catalog_products p on p.id = c.product_id
            where %s and p.slug in (%s)
            group by p.slug order by p.slug
            """.formatted(VISIBLE_PRODUCT, marks),
            (rs, n) -> new ProductRating(rs.getString("slug"), rs.getLong("c"),
                ProductReviewRules.average(rs.getLong("s"), rs.getLong("c"))),
            clean.toArray());
    }

    @Transactional(readOnly = true)
    public Summary summary(long productId) {
        return jdbc.query("""
            select count(*) as c, coalesce(sum(rating), 0) as s,
                   count(*) filter (where rating = 1) as r1, count(*) filter (where rating = 2) as r2,
                   count(*) filter (where rating = 3) as r3, count(*) filter (where rating = 4) as r4,
                   count(*) filter (where rating = 5) as r5
            from product_reviews_counted where product_id = ?
            """,
            (rs, n) -> {
                Map<String, Long> distribution = new LinkedHashMap<>();
                for (int star = 5; star >= 1; star--) distribution.put(String.valueOf(star), rs.getLong("r" + star));
                long count = rs.getLong("c");
                return new Summary(count, ProductReviewRules.average(rs.getLong("s"), count), distribution);
            }, productId).getFirst();
    }

    @Transactional(readOnly = true)
    public MinePage mine(long accountId, int page, int size) {
        int pageSize = Math.min(50, Math.max(1, size));
        int pageIndex = Math.max(0, page);
        Long total = jdbc.queryForObject(
            "select count(*) from product_reviews where account_id = ?", Long.class, accountId);
        List<MyReview> items = jdbc.query(MINE_SELECT + """
            where rv.account_id = ?
            order by rv.created_at desc, rv.id desc
            limit ? offset ?
            """, (rs, n) -> myView(rs, brand.getBrandName()), accountId, pageSize, (long) pageIndex * pageSize);
        return new MinePage(items, pageIndex, pageSize, total == null ? 0 : total);
    }

    /** Delivered, paid, not fully refunded purchases the customer has not reviewed yet (one per product). */
    @Transactional(readOnly = true)
    public List<PendingProduct> awaiting(long accountId) {
        return jdbc.query("""
            select distinct on (p.id) p.slug, p.name, ol.sku_code, o.order_key,
                   (select max(s.delivered_at) from commerce_shipments s
                    where s.order_id = o.id and s.status = 'DELIVERED') as delivered_at
            from commerce_orders o
            join commerce_order_lines ol on ol.order_id = o.id
            join catalog_skus k on k.id = ol.sku_id
            join catalog_products p on p.id = k.product_id
            where o.account_id = ? and o.status = 'PAID' and o.fulfilment_status = 'DELIVERED'
              and %s and %s < ol.quantity
              and not exists (select 1 from product_reviews rv where rv.account_id = o.account_id and rv.product_id = p.id)
            order by p.id, o.paid_at desc nulls last, o.id desc
            """.formatted(VISIBLE_PRODUCT, REFUNDED_QTY),
            (rs, n) -> new PendingProduct(rs.getString("slug"), rs.getString("name"), rs.getString("sku_code"),
                rs.getString("order_key"), rs.getObject("delivered_at", OffsetDateTime.class)),
            accountId);
    }

    @Transactional
    public SubmitResult submit(long accountId, String clientAddress, String productSlug, Integer ratingValue,
                               String titleText, String bodyText, String requestId) {
        String key = ProductReviewRules.requestId(requestId);

        // Serialise per account: pending cap, one-per-product and idempotent insert cannot race.
        AccountRow account = jdbc.query("""
            select full_name, status, email_verified_at is not null as verified
            from customer_accounts where id = ? for update
            """,
            (rs, n) -> new AccountRow(rs.getString("full_name"), rs.getString("status"), rs.getBoolean("verified")),
            accountId).stream().findFirst().orElseThrow(() ->
                new ProductReviewException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
        if (!"ACTIVE".equals(account.status()) || !account.verified()) {
            throw new ProductReviewException(HttpStatus.FORBIDDEN,
                "Değerlendirme yazmak için e-posta adresini doğrulamalısın.");
        }

        String slug = productSlug == null ? "" : productSlug.trim();
        List<ExistingRow> replay = jdbc.query("""
            select rv.id, rv.rating, rv.title, rv.body, p.slug
            from product_reviews rv join catalog_products p on p.id = rv.product_id
            where rv.account_id = ? and rv.client_request_id = ?
            """,
            (rs, n) -> new ExistingRow(rs.getLong("id"), rs.getInt("rating"), rs.getString("title"),
                rs.getString("body"), rs.getString("slug")),
            accountId, key);
        if (!replay.isEmpty()) {
            ExistingRow existing = replay.getFirst();
            boolean same = existing.slug().equals(slug)
                && ratingValue != null && existing.rating() == ratingValue
                && Objects.equals(existing.title(), safeTitle(titleText))
                && Objects.equals(existing.body(), safeBody(bodyText));
            if (!same) {
                throw new ProductReviewException(HttpStatus.CONFLICT,
                    "Bu istek numarası farklı bir değerlendirme için kullanılmış.");
            }
            return new SubmitResult(load(existing.id()), false);
        }

        rateLimits.consume(RATE_SCOPE, "acct:" + accountId, properties.getMaxReviewsPerWindow());
        rateLimits.consume(RATE_SCOPE_IP, clientAddress, properties.getMaxReviewsPerWindow() * 4);

        int rating = ProductReviewRules.rating(ratingValue);
        String title = ProductReviewRules.title(titleText);
        String body = ProductReviewRules.body(bodyText);
        long productId = visibleProductId(slug);

        PurchaseLine line = purchaseLine(accountId, productId);

        List<ExistingReview> own = jdbc.query(
            "select id, status from product_reviews where account_id = ? and product_id = ?",
            (rs, n) -> new ExistingReview(rs.getLong("id"), rs.getString("status")), accountId, productId);
        String display = ProductQaRules.maskName(account.fullName());
        if (!own.isEmpty()) {
            ExistingReview existing = own.getFirst();
            if (!"REJECTED".equals(existing.status())) {
                throw new ProductReviewException(HttpStatus.CONFLICT, "Bu ürünü zaten değerlendirdin.");
            }
            // A rejected review may be corrected once more; it goes back to the moderation queue.
            jdbc.update("""
                update product_reviews
                set rating = ?, title = ?, body = ?, status = 'PENDING', moderation_reason = null,
                    moderated_at = null, moderated_by = null, client_request_id = ?, created_at = now(),
                    order_id = ?, line_no = ?, sku_code = ?, product_name = ?, reviewer_display = ?
                where id = ?
                """, rating, title, body, key, line.orderId(), line.lineNo(), line.skuCode(), line.productName(),
                display, existing.id());
            return new SubmitResult(load(existing.id()), true);
        }

        Long pending = jdbc.queryForObject(
            "select count(*) from product_reviews where account_id = ? and status = 'PENDING'",
            Long.class, accountId);
        if (pending != null && pending >= Math.max(1, properties.getMaxPendingPerAccount())) {
            throw new ProductReviewException(HttpStatus.CONFLICT,
                "İncelenmeyi bekleyen çok sayıda değerlendirmen var. Önce bunların yayımlanmasını bekle.");
        }

        long id = jdbc.queryForObject("""
            insert into product_reviews(product_id, account_id, order_id, line_no, sku_code, product_name,
                                        reviewer_display, client_request_id, rating, title, body)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
            """, Long.class, productId, accountId, line.orderId(), line.lineNo(), line.skuCode(),
            line.productName(), display, key, rating, title, body);
        return new SubmitResult(load(id), true);
    }

    /** Newest delivered, paid line of the product that is not fully refunded; precise 403 otherwise. */
    private PurchaseLine purchaseLine(long accountId, long productId) {
        List<PurchaseRow> rows = jdbc.query("""
            select ol.order_id, ol.line_no, ol.sku_code, ol.product_name,
                   o.fulfilment_status = 'DELIVERED' as delivered,
                   %s >= ol.quantity as fully_refunded
            from commerce_orders o
            join commerce_order_lines ol on ol.order_id = o.id
            join catalog_skus k on k.id = ol.sku_id
            where o.account_id = ? and o.status = 'PAID' and k.product_id = ?
            order by o.paid_at desc nulls last, o.id desc, ol.line_no
            """.formatted(REFUNDED_QTY),
            (rs, n) -> new PurchaseRow(
                new PurchaseLine(rs.getLong("order_id"), rs.getInt("line_no"), rs.getString("sku_code"),
                    rs.getString("product_name")),
                rs.getBoolean("delivered"), rs.getBoolean("fully_refunded")),
            accountId, productId);
        if (rows.isEmpty()) {
            throw new ProductReviewException(HttpStatus.FORBIDDEN,
                "Yalnızca satın aldığın ürünleri değerlendirebilirsin.");
        }
        for (PurchaseRow row : rows) {
            if (row.delivered() && !row.fullyRefunded()) return row.line();
        }
        boolean anyDelivered = rows.stream().anyMatch(PurchaseRow::delivered);
        throw new ProductReviewException(HttpStatus.FORBIDDEN, anyDelivered
            ? "İadesi tamamlanan ürünler değerlendirilemez."
            : "Ürünü teslim aldıktan sonra değerlendirebilirsin.");
    }

    private MyReview load(long id) {
        return jdbc.query(MINE_SELECT + " where rv.id = ?", (rs, n) -> myView(rs, brand.getBrandName()), id).getFirst();
    }

    private static final String MINE_SELECT = """
        select rv.review_key, rv.rating, rv.title, rv.body, rv.status, rv.moderation_reason, rv.created_at,
               p.slug, p.name, rv.reply_body, rv.replied_at,
               exists (select 1 from product_reviews_counted c where c.review_id = rv.id) as counted
        from product_reviews rv join catalog_products p on p.id = rv.product_id
        """;

    private static MyReview myView(java.sql.ResultSet rs, String storeAuthor) throws java.sql.SQLException {
        String status = rs.getString("status");
        boolean showReply = "PUBLISHED".equals(status) && rs.getString("reply_body") != null;
        return new MyReview(
            rs.getObject("review_key", UUID.class).toString(),
            rs.getString("slug"),
            rs.getString("name"),
            rs.getInt("rating"),
            rs.getString("title"),
            rs.getString("body"),
            status,
            "REJECTED".equals(status) ? rs.getString("moderation_reason") : null,
            rs.getObject("created_at", OffsetDateTime.class),
            "PUBLISHED".equals(status) && rs.getBoolean("counted"),
            showReply ? new StoreReply(storeAuthor, rs.getString("reply_body"),
                rs.getObject("replied_at", OffsetDateTime.class)) : null);
    }

    private static String safeTitle(String value) {
        try { return ProductReviewRules.title(value); } catch (ProductReviewException invalid) { return "\u0000"; }
    }

    private static String safeBody(String value) {
        try { return ProductReviewRules.body(value); } catch (ProductReviewException invalid) { return "\u0000"; }
    }

    private long visibleProductId(String slug) {
        return jdbc.query("select id from catalog_products p where p.slug = ? and " + VISIBLE_PRODUCT,
                (rs, n) -> rs.getLong(1), slug == null ? "" : slug.trim())
            .stream().findFirst()
            .orElseThrow(() -> new ProductReviewException(HttpStatus.NOT_FOUND, "Ürün bulunamadı."));
    }

    public record StoreReply(String author, String body, OffsetDateTime repliedAt) {}

    public record Summary(long count, BigDecimal average, Map<String, Long> distribution) {}

    public record PublicReview(String key, String reviewerDisplay, int rating, String title, String body,
                               OffsetDateTime reviewedAt, StoreReply reply) {}

    public record PublicPage(Summary summary, List<PublicReview> items, int page, int size, long totalItems,
                             boolean hasMore) {}

    public record ProductRating(String slug, long count, BigDecimal average) {}

    public record MyReview(String key, String productSlug, String productName, int rating, String title, String body,
                           String status, String rejectReason, OffsetDateTime createdAt, boolean countsTowardRating,
                           StoreReply reply) {}

    public record MinePage(List<MyReview> items, int page, int size, long totalItems) {}

    public record PendingProduct(String productSlug, String productName, String skuCode, String orderKey,
                                 OffsetDateTime deliveredAt) {}

    public record SubmitResult(MyReview review, boolean created) {}

    private record AccountRow(String fullName, String status, boolean verified) {}

    private record ExistingRow(long id, int rating, String title, String body, String slug) {}

    private record ExistingReview(long id, String status) {}

    private record PurchaseLine(long orderId, int lineNo, String skuCode, String productName) {}

    private record PurchaseRow(PurchaseLine line, boolean delivered, boolean fullyRefunded) {}
}
