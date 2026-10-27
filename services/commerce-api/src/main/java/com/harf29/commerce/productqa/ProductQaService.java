package com.harf29.commerce.productqa;

import com.harf29.commerce.account.AccountRateLimitService;
import com.harf29.commerce.brand.BrandProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer facing side of product Q&amp;A: public list of published questions, asking (verified,
 * logged-in customers only) and "my questions". Authorization lives here and in the controllers'
 * security matchers; nothing trusts client-supplied account ids.
 */
@Service
public class ProductQaService {
    static final String RATE_SCOPE = "product-question";
    static final String RATE_SCOPE_IP = "product-question-ip";
    static final int MAX_PAGE_SIZE = 20;

    private final JdbcTemplate jdbc;
    private final ProductQaProperties properties;
    private final AccountRateLimitService rateLimits;
    private final BrandProperties brand;

    public ProductQaService(JdbcTemplate jdbc, ProductQaProperties properties, AccountRateLimitService rateLimits,
                            BrandProperties brand) {
        this.brand = brand;
        this.jdbc = jdbc;
        this.properties = properties;
        this.rateLimits = rateLimits;
    }

    /** Published questions of a currently visible product; 404 otherwise. Newest answered first. */
    @Transactional(readOnly = true)
    public PublicPage publicList(String slug, int page, int size) {
        long productId = visibleProductId(slug);
        int pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        int pageIndex = Math.max(0, page);
        Long total = jdbc.queryForObject(
            "select count(*) from product_questions where product_id = ? and status = 'PUBLISHED'",
            Long.class, productId);
        List<PublicQuestion> items = jdbc.query("""
            select question_key, asker_display, body, coalesce(published_at, created_at) as asked_at,
                   answer_body, answered_at
            from product_questions
            where product_id = ? and status = 'PUBLISHED'
            order by (answer_body is not null) desc, coalesce(answered_at, published_at) desc, id desc
            limit ? offset ?
            """,
            (rs, n) -> new PublicQuestion(
                rs.getObject("question_key", UUID.class).toString(),
                rs.getString("asker_display"),
                rs.getString("body"),
                rs.getObject("asked_at", OffsetDateTime.class),
                rs.getString("answer_body") == null ? null : new PublicAnswer(
                    brand.getBrandName(),
                    rs.getString("answer_body"),
                    rs.getObject("answered_at", OffsetDateTime.class))),
            productId, pageSize, (long) pageIndex * pageSize);
        long totalItems = total == null ? 0 : total;
        return new PublicPage(items, pageIndex, pageSize, totalItems, (long) (pageIndex + 1) * pageSize < totalItems);
    }

    @Transactional(readOnly = true)
    public MinePage mine(long accountId, int page, int size) {
        int pageSize = Math.min(50, Math.max(1, size));
        int pageIndex = Math.max(0, page);
        Long total = jdbc.queryForObject(
            "select count(*) from product_questions where account_id = ?", Long.class, accountId);
        List<MyQuestion> items = jdbc.query("""
            select q.question_key, q.body, q.status, q.moderation_reason, q.created_at,
                   p.slug, p.name, q.answer_body, q.answered_at
            from product_questions q join catalog_products p on p.id = q.product_id
            where q.account_id = ?
            order by q.created_at desc, q.id desc
            limit ? offset ?
            """,
            (rs, n) -> myView(rs, brand.getBrandName()), accountId, pageSize, (long) pageIndex * pageSize);
        return new MinePage(items, pageIndex, pageSize, total == null ? 0 : total);
    }

    @Transactional
    public AskResult ask(long accountId, String clientAddress, String productSlug, String question, String requestId) {
        String key = ProductQaRules.requestId(requestId);

        // Serialise per account: pending cap and idempotent insert cannot race.
        AccountRow account = jdbc.query("""
            select full_name, status, email_verified_at is not null as verified
            from customer_accounts where id = ? for update
            """,
            (rs, n) -> new AccountRow(rs.getString("full_name"), rs.getString("status"), rs.getBoolean("verified")),
            accountId).stream().findFirst().orElseThrow(() ->
                new ProductQaException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
        if (!"ACTIVE".equals(account.status()) || !account.verified()) {
            throw new ProductQaException(HttpStatus.FORBIDDEN, "Soru sormak için e-posta adresini doğrulamalısın.");
        }

        String slug = productSlug == null ? "" : productSlug.trim();
        List<ExistingRow> replay = jdbc.query("""
            select q.id, q.body, p.slug from product_questions q join catalog_products p on p.id = q.product_id
            where q.account_id = ? and q.client_request_id = ?
            """,
            (rs, n) -> new ExistingRow(rs.getLong("id"), rs.getString("body"), rs.getString("slug")),
            accountId, key);
        if (!replay.isEmpty()) {
            ExistingRow existing = replay.getFirst();
            boolean sameQuestion = existing.slug().equals(slug)
                && existing.body().equals(safeNormalise(question));
            if (!sameQuestion) {
                throw new ProductQaException(HttpStatus.CONFLICT,
                    "Bu istek numarası farklı bir soru için kullanılmış.");
            }
            return new AskResult(load(existing.id()), false);
        }

        rateLimits.consume(RATE_SCOPE, "acct:" + accountId, properties.getMaxQuestionsPerWindow());
        rateLimits.consume(RATE_SCOPE_IP, clientAddress, properties.getMaxQuestionsPerWindow() * 4);

        String body = ProductQaRules.question(question);
        long productId = visibleProductId(slug);

        Long pending = jdbc.queryForObject(
            "select count(*) from product_questions where account_id = ? and status = 'PENDING'",
            Long.class, accountId);
        if (pending != null && pending >= Math.max(1, properties.getMaxPendingPerAccount())) {
            throw new ProductQaException(HttpStatus.CONFLICT,
                "İncelenmeyi bekleyen çok sayıda sorun var. Önce bunların yayımlanmasını bekle.");
        }
        Long duplicate = jdbc.queryForObject("""
            select count(*) from product_questions
            where account_id = ? and product_id = ? and body = ? and status in ('PENDING', 'PUBLISHED')
            """, Long.class, accountId, productId, body);
        if (duplicate != null && duplicate > 0) {
            throw new ProductQaException(HttpStatus.CONFLICT, "Bu soruyu bu ürün için zaten sordun.");
        }

        long id = jdbc.queryForObject("""
            insert into product_questions(product_id, account_id, asker_display, client_request_id, body)
            values (?, ?, ?, ?, ?) returning id
            """, Long.class, productId, accountId, ProductQaRules.maskName(account.fullName()), key, body);
        return new AskResult(load(id), true);
    }

    private MyQuestion load(long id) {
        return jdbc.query("""
            select q.question_key, q.body, q.status, q.moderation_reason, q.created_at,
                   p.slug, p.name, q.answer_body, q.answered_at
            from product_questions q join catalog_products p on p.id = q.product_id
            where q.id = ?
            """, (rs, n) -> myView(rs, brand.getBrandName()), id).getFirst();
    }

    private static MyQuestion myView(java.sql.ResultSet rs, String staffAuthor) throws java.sql.SQLException {
        String status = rs.getString("status");
        boolean showAnswer = "PUBLISHED".equals(status) && rs.getString("answer_body") != null;
        boolean showReason = "REJECTED".equals(status);
        return new MyQuestion(
            rs.getObject("question_key", UUID.class).toString(),
            rs.getString("slug"),
            rs.getString("name"),
            rs.getString("body"),
            status,
            showReason ? rs.getString("moderation_reason") : null,
            rs.getObject("created_at", OffsetDateTime.class),
            showAnswer ? new PublicAnswer(staffAuthor, rs.getString("answer_body"),
                rs.getObject("answered_at", OffsetDateTime.class)) : null);
    }

    private static String safeNormalise(String question) {
        try {
            return ProductQaRules.question(question);
        } catch (ProductQaException invalid) {
            return "";
        }
    }

    private long visibleProductId(String slug) {
        return jdbc.query("""
            select id from catalog_products
            where slug = ? and is_active = true and publication_status = 'PUBLISHED' and published_at <= now()
            """, (rs, n) -> rs.getLong(1), slug == null ? "" : slug.trim())
            .stream().findFirst()
            .orElseThrow(() -> new ProductQaException(HttpStatus.NOT_FOUND, "Ürün bulunamadı."));
    }

    public record PublicAnswer(String author, String body, OffsetDateTime answeredAt) {}

    public record PublicQuestion(String key, String askerDisplay, String question, OffsetDateTime askedAt,
                                 PublicAnswer answer) {}

    public record PublicPage(List<PublicQuestion> items, int page, int size, long totalItems, boolean hasMore) {}

    public record MyQuestion(String key, String productSlug, String productName, String question, String status,
                             String rejectReason, OffsetDateTime askedAt, PublicAnswer answer) {}

    public record MinePage(List<MyQuestion> items, int page, int size, long totalItems) {}

    public record AskResult(MyQuestion question, boolean created) {}

    private record AccountRow(String fullName, String status, boolean verified) {}

    private record ExistingRow(long id, String body, String slug) {}
}
