package com.harf29.commerce.productqa;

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
 * Staff side: queue, answers (author is always shown as the configured store brand name) and moderation. Every
 * state change and answer edit is written to staff_audit_events; the previous answer text is kept
 * there so an edit never loses history. Callers must already hold ADMIN/MANAGEMENT/SUPPORT/CONTENT.
 */
@Service
public class ProductQaModerationService {
    static final Set<String> STATUSES = Set.of("PENDING", "PUBLISHED", "REJECTED", "HIDDEN");
    static final int MAX_PAGE_SIZE = 100;

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final BrandProperties brand;

    public ProductQaModerationService(JdbcTemplate jdbc, StaffAuditRepository audit, BrandProperties brand) {
        this.brand = brand;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Queue queue(String status, String productSlug, boolean unanswered, int page, int size) {
        String statusFilter = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        if (statusFilter != null && !STATUSES.contains(statusFilter)) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Geçersiz durum.");
        }
        String slugFilter = productSlug == null || productSlug.isBlank() ? null : productSlug.trim();
        int pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        int pageIndex = Math.max(0, page);

        Long total = jdbc.queryForObject("""
            select count(*) from product_questions q join catalog_products p on p.id = q.product_id
            where (?::text is null or q.status = ?) and (?::text is null or p.slug = ?)
              and (? = false or q.answer_body is null)
            """, Long.class, statusFilter, statusFilter, slugFilter, slugFilter, unanswered);
        List<StaffQuestion> items = jdbc.query(SELECT + """
            where (?::text is null or q.status = ?) and (?::text is null or p.slug = ?)
              and (? = false or q.answer_body is null)
            order by (q.status = 'PENDING') desc,
                     case when q.status = 'PENDING' then q.created_at end asc,
                     q.created_at desc, q.id desc
            limit ? offset ?
            """,
            (rs, n) -> view(rs, brand.getBrandName()),
            statusFilter, statusFilter, slugFilter, slugFilter, unanswered, pageSize, (long) pageIndex * pageSize);

        Map<String, Long> counts = new LinkedHashMap<>();
        for (String s : List.of("PENDING", "PUBLISHED", "REJECTED", "HIDDEN")) counts.put(s, 0L);
        jdbc.query("select status, count(*) as c from product_questions group by status",
            rs -> { counts.put(rs.getString("status"), rs.getLong("c")); });
        return new Queue(items, pageIndex, pageSize, total == null ? 0 : total, counts);
    }

    @Transactional(readOnly = true)
    public StaffQuestion get(long id) {
        return jdbc.query(SELECT + " where q.id = ?", (rs, n) -> view(rs, brand.getBrandName()), id)
            .stream().findFirst().orElseThrow(ProductQaModerationService::notFound);
    }

    @Transactional
    public StaffQuestion publish(long staffId, long id) {
        Row row = lock(id);
        if ("PUBLISHED".equals(row.status())) return get(id);
        if (!Set.of("PENDING", "HIDDEN").contains(row.status())) throw invalid(row.status(), "yayımlanamaz");
        jdbc.update("""
            update product_questions
            set status = 'PUBLISHED', moderation_reason = null, published_at = coalesce(published_at, now()),
                moderated_at = now(), moderated_by = ?
            where id = ?
            """, staffId, id);
        audit.record(staffId, "PRODUCT_QUESTION_PUBLISHED", "PRODUCT_QUESTION", String.valueOf(id),
            Map.of("from", row.status(), "productSlug", row.slug()));
        return get(id);
    }

    @Transactional
    public StaffQuestion reject(long staffId, long id, String reasonText) {
        String reason = ProductQaRules.reason(reasonText, true);
        Row row = lock(id);
        if ("REJECTED".equals(row.status())) return get(id);
        if (!"PENDING".equals(row.status())) throw invalid(row.status(), "reddedilemez");
        jdbc.update("""
            update product_questions
            set status = 'REJECTED', moderation_reason = ?, moderated_at = now(), moderated_by = ?
            where id = ?
            """, reason, staffId, id);
        audit.record(staffId, "PRODUCT_QUESTION_REJECTED", "PRODUCT_QUESTION", String.valueOf(id),
            Map.of("from", row.status(), "productSlug", row.slug(), "reason", reason));
        return get(id);
    }

    @Transactional
    public StaffQuestion hide(long staffId, long id, String reasonText) {
        String reason = ProductQaRules.reason(reasonText, false);
        Row row = lock(id);
        if ("HIDDEN".equals(row.status())) return get(id);
        if (!"PUBLISHED".equals(row.status())) throw invalid(row.status(), "gizlenemez");
        jdbc.update("""
            update product_questions
            set status = 'HIDDEN', moderation_reason = ?, moderated_at = now(), moderated_by = ?
            where id = ?
            """, reason, staffId, id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("from", row.status());
        meta.put("productSlug", row.slug());
        if (reason != null) meta.put("reason", reason);
        audit.record(staffId, "PRODUCT_QUESTION_HIDDEN", "PRODUCT_QUESTION", String.valueOf(id), meta);
        return get(id);
    }

    /** First answer or an edit of the existing one; only for questions that can still be public. */
    @Transactional
    public StaffQuestion answer(long staffId, long id, String answerText) {
        String text = ProductQaRules.answer(answerText);
        Row row = lock(id);
        if (!Set.of("PENDING", "PUBLISHED").contains(row.status())) throw invalid(row.status(), "yanıtlanamaz");
        if (text.equals(row.answer())) return get(id);
        jdbc.update("""
            update product_questions
            set answer_body = ?, answered_by = ?,
                answered_at = coalesce(answered_at, now()),
                answer_updated_at = case when answer_body is null then null else now() end
            where id = ?
            """, text, staffId, id);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("productSlug", row.slug());
        meta.put("status", row.status());
        if (row.answer() != null) {
            meta.put("previousAnswer", row.answer());
            meta.put("previousAnsweredAt", String.valueOf(row.answeredAt()));
        }
        audit.record(staffId, row.answer() == null ? "PRODUCT_QUESTION_ANSWERED" : "PRODUCT_QUESTION_ANSWER_EDITED",
            "PRODUCT_QUESTION", String.valueOf(id), meta);
        return get(id);
    }

    private Row lock(long id) {
        return jdbc.query("""
            select q.status, q.answer_body, q.answered_at, p.slug
            from product_questions q join catalog_products p on p.id = q.product_id
            where q.id = ? for update of q
            """,
            (rs, n) -> new Row(rs.getString("status"), rs.getString("answer_body"),
                rs.getObject("answered_at", OffsetDateTime.class), rs.getString("slug")),
            id).stream().findFirst().orElseThrow(ProductQaModerationService::notFound);
    }

    private static ProductQaException notFound() {
        return new ProductQaException(HttpStatus.NOT_FOUND, "Soru bulunamadı.");
    }

    private static ProductQaException invalid(String status, String what) {
        return new ProductQaException(HttpStatus.CONFLICT, "Bu soru " + status + " durumunda; " + what + ".");
    }

    private static final String SELECT = """
        select q.id, q.question_key, q.body, q.asker_display, q.status, q.moderation_reason,
               q.created_at, q.published_at, q.moderated_at, q.answer_body, q.answered_at, q.answer_updated_at,
               p.id as product_id, p.slug, p.name
        from product_questions q join catalog_products p on p.id = q.product_id
        """;

    private static StaffQuestion view(java.sql.ResultSet rs, String staffAuthor) throws java.sql.SQLException {
        return new StaffQuestion(
            rs.getLong("id"),
            rs.getObject("question_key", UUID.class).toString(),
            rs.getLong("product_id"),
            rs.getString("slug"),
            rs.getString("name"),
            rs.getString("body"),
            rs.getString("asker_display"),
            rs.getString("status"),
            rs.getString("moderation_reason"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("published_at", OffsetDateTime.class),
            rs.getObject("moderated_at", OffsetDateTime.class),
            rs.getString("answer_body") == null ? null : new StaffAnswer(
                staffAuthor, rs.getString("answer_body"),
                rs.getObject("answered_at", OffsetDateTime.class),
                rs.getObject("answer_updated_at", OffsetDateTime.class)));
    }

    public record StaffAnswer(String author, String body, OffsetDateTime answeredAt, OffsetDateTime updatedAt) {}

    public record StaffQuestion(long id, String key, long productId, String productSlug, String productName, String question,
                                String askerDisplay, String status, String reason, OffsetDateTime createdAt,
                                OffsetDateTime publishedAt, OffsetDateTime moderatedAt, StaffAnswer answer) {}

    public record Queue(List<StaffQuestion> items, int page, int size, long totalItems, Map<String, Long> counts) {}

    private record Row(String status, String answer, OffsetDateTime answeredAt, String slug) {}
}
