package com.harf29.commerce.productreview;

import com.harf29.commerce.brand.BrandProperties;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff side: queue, store replies (author is always shown as the configured store brand name) and moderation.
 * Every state change and reply edit is written to staff_audit_events; the previous reply text is
 * kept there so an edit never loses history. Callers must already hold
 * ADMIN/MANAGEMENT/SUPPORT/CONTENT.
 */
@Service
public class ProductReviewModerationService {
    static final Set<String> STATUSES = Set.of("PENDING", "PUBLISHED", "REJECTED", "HIDDEN");
    static final int MAX_PAGE_SIZE = 100;

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final BrandProperties brand;

    public ProductReviewModerationService(JdbcTemplate jdbc, StaffAuditRepository audit, BrandProperties brand) {
        this.brand = brand;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Queue queue(String status, String productSlug, int page, int size) {
        String statusFilter = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        if (statusFilter != null && !STATUSES.contains(statusFilter)) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST, "Geçersiz durum.");
        }
        String slugFilter = productSlug == null || productSlug.isBlank() ? null : productSlug.trim();
        int pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        int pageIndex = Math.max(0, page);

        Long total = jdbc.queryForObject("""
            select count(*) from product_reviews rv join catalog_products p on p.id = rv.product_id
            where (?::text is null or rv.status = ?) and (?::text is null or p.slug = ?)
            """, Long.class, statusFilter, statusFilter, slugFilter, slugFilter);
        List<StaffReview> items = jdbc.query(SELECT + """
            where (?::text is null or rv.status = ?) and (?::text is null or p.slug = ?)
            order by (rv.status = 'PENDING') desc,
                     case when rv.status = 'PENDING' then rv.created_at end asc,
                     rv.created_at desc, rv.id desc
            limit ? offset ?
            """,
            (rs, n) -> view(rs, brand.getBrandName()),
            statusFilter, statusFilter, slugFilter, slugFilter, pageSize, (long) pageIndex * pageSize);

        Map<String, Long> counts = new LinkedHashMap<>();
        for (String s : List.of("PENDING", "PUBLISHED", "REJECTED", "HIDDEN")) counts.put(s, 0L);
        jdbc.query("select status, count(*) as c from product_reviews group by status",
            rs -> { counts.put(rs.getString("status"), rs.getLong("c")); });
        return new Queue(items, pageIndex, pageSize, total == null ? 0 : total, counts);
    }

    @Transactional(readOnly = true)
    public StaffReview get(long id) {
        return jdbc.query(SELECT + " where rv.id = ?", (rs, n) -> view(rs, brand.getBrandName()), id)
            .stream().findFirst().orElseThrow(ProductReviewModerationService::notFound);
    }

    @Transactional
    public StaffReview publish(long staffId, long id) {
        Row row = lock(id);
        if ("PUBLISHED".equals(row.status())) return get(id);
        if (!Set.of("PENDING", "HIDDEN").contains(row.status())) throw invalid(row.status(), "yayımlanamaz");
        jdbc.update("""
            update product_reviews
            set status = 'PUBLISHED', moderation_reason = null, published_at = coalesce(published_at, now()),
                moderated_at = now(), moderated_by = ?
            where id = ?
            """, staffId, id);
        audit.record(staffId, "PRODUCT_REVIEW_PUBLISHED", "PRODUCT_REVIEW", String.valueOf(id),
            Map.of("from", row.status(), "productSlug", row.slug()));
        return get(id);
    }

    @Transactional
    public StaffReview reject(long staffId, long id, String reasonText) {
        String reason = ProductReviewRules.reason(reasonText, true);
        Row row = lock(id);
        if ("REJECTED".equals(row.status())) return get(id);
        if (!"PENDING".equals(row.status())) throw invalid(row.status(), "reddedilemez");
        jdbc.update("""
            update product_reviews
            set status = 'REJECTED', moderation_reason = ?, moderated_at = now(), moderated_by = ?
            where id = ?
            """, reason, staffId, id);
        audit.record(staffId, "PRODUCT_REVIEW_REJECTED", "PRODUCT_REVIEW", String.valueOf(id),
            Map.of("from", row.status(), "productSlug", row.slug(), "reason", reason));
        return get(id);
    }

    @Transactional
    public StaffReview hide(long staffId, long id, String reasonText) {
        String reason = ProductReviewRules.reason(reasonText, false);
        Row row = lock(id);
        if ("HIDDEN".equals(row.status())) return get(id);
        if (!"PUBLISHED".equals(row.status())) throw invalid(row.status(), "gizlenemez");
        jdbc.update("""
            update product_reviews
            set status = 'HIDDEN', moderation_reason = ?, moderated_at = now(), moderated_by = ?
            where id = ?
            """, reason, staffId, id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("from", row.status());
        meta.put("productSlug", row.slug());
        if (reason != null) meta.put("reason", reason);
        audit.record(staffId, "PRODUCT_REVIEW_HIDDEN", "PRODUCT_REVIEW", String.valueOf(id), meta);
        return get(id);
    }

    /** First store reply or an edit of the existing one; only for reviews that can still be public. */
    @Transactional
    public StaffReview reply(long staffId, long id, String replyText) {
        String text = ProductReviewRules.reply(replyText);
        Row row = lock(id);
        if (!Set.of("PENDING", "PUBLISHED").contains(row.status())) throw invalid(row.status(), "yanıtlanamaz");
        if (text.equals(row.reply())) return get(id);
        jdbc.update("""
            update product_reviews
            set reply_body = ?, replied_by = ?,
                replied_at = coalesce(replied_at, now()),
                reply_updated_at = case when reply_body is null then null else now() end
            where id = ?
            """, text, staffId, id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("productSlug", row.slug());
        meta.put("status", row.status());
        if (row.reply() != null) {
            meta.put("previousReply", row.reply());
            meta.put("previousRepliedAt", String.valueOf(row.repliedAt()));
        }
        audit.record(staffId, row.reply() == null ? "PRODUCT_REVIEW_REPLIED" : "PRODUCT_REVIEW_REPLY_EDITED",
            "PRODUCT_REVIEW", String.valueOf(id), meta);
        return get(id);
    }

    private Row lock(long id) {
        return jdbc.query("""
            select rv.status, rv.reply_body, rv.replied_at, p.slug
            from product_reviews rv join catalog_products p on p.id = rv.product_id
            where rv.id = ? for update of rv
            """,
            (rs, n) -> new Row(rs.getString("status"), rs.getString("reply_body"),
                rs.getObject("replied_at", OffsetDateTime.class), rs.getString("slug")),
            id).stream().findFirst().orElseThrow(ProductReviewModerationService::notFound);
    }

    private static ProductReviewException notFound() {
        return new ProductReviewException(HttpStatus.NOT_FOUND, "Değerlendirme bulunamadı.");
    }

    private static ProductReviewException invalid(String status, String what) {
        return new ProductReviewException(HttpStatus.CONFLICT, "Bu değerlendirme " + status + " durumunda; " + what + ".");
    }

    private static final String SELECT = """
        select rv.id, rv.review_key, rv.rating, rv.title, rv.body, rv.reviewer_display, rv.status,
               rv.moderation_reason, rv.created_at, rv.published_at, rv.moderated_at,
               rv.reply_body, rv.replied_at, rv.reply_updated_at, rv.sku_code, o.order_key,
               p.id as product_id, p.slug, p.name,
               exists (select 1 from product_reviews_counted c where c.review_id = rv.id) as counted,
               (%s) >= ol.quantity as fully_refunded
        from product_reviews rv
        join catalog_products p on p.id = rv.product_id
        join commerce_orders o on o.id = rv.order_id
        join commerce_order_lines ol on ol.order_id = rv.order_id and ol.line_no = rv.line_no
        """.formatted(ProductReviewService.REFUNDED_QTY);

    private static StaffReview view(java.sql.ResultSet rs, String storeAuthor) throws java.sql.SQLException {
        return new StaffReview(
            rs.getLong("id"),
            rs.getObject("review_key", UUID.class).toString(),
            rs.getLong("product_id"),
            rs.getString("slug"),
            rs.getString("name"),
            rs.getInt("rating"),
            rs.getString("title"),
            rs.getString("body"),
            rs.getString("reviewer_display"),
            rs.getString("status"),
            rs.getString("moderation_reason"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("published_at", OffsetDateTime.class),
            rs.getObject("moderated_at", OffsetDateTime.class),
            rs.getString("sku_code"),
            rs.getString("order_key"),
            rs.getBoolean("fully_refunded"),
            rs.getBoolean("counted"),
            rs.getString("reply_body") == null ? null : new StaffReply(
                storeAuthor, rs.getString("reply_body"),
                rs.getObject("replied_at", OffsetDateTime.class),
                rs.getObject("reply_updated_at", OffsetDateTime.class)));
    }

    public record StaffReply(String author, String body, OffsetDateTime repliedAt, OffsetDateTime updatedAt) {}

    public record StaffReview(long id, String key, long productId, String productSlug, String productName, int rating,
                              String title, String body, String reviewerDisplay, String status, String reason,
                              OffsetDateTime createdAt, OffsetDateTime publishedAt, OffsetDateTime moderatedAt,
                              String skuCode, String orderKey, boolean fullyRefunded, boolean countsTowardRating,
                              StaffReply reply) {}

    public record Queue(List<StaffReview> items, int page, int size, long totalItems, Map<String, Long> counts) {}

    private record Row(String status, String reply, OffsetDateTime repliedAt, String slug) {}
}
