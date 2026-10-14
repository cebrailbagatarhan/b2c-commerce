package com.harf29.commerce.productqa;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** KVKK hooks for AccountPrivacyService: export of own questions and erasure of the account link. */
public final class ProductQaPrivacy {
    private ProductQaPrivacy() {}

    public static List<Map<String, Object>> export(JdbcTemplate jdbc, long accountId) {
        return jdbc.queryForList("""
            select q.question_key as "questionKey", p.slug as "productSlug", p.name as "productName",
                   q.body as "question", q.status, q.asker_display as "displayedAs",
                   q.moderation_reason as "moderationReason", q.created_at as "createdAt",
                   q.answer_body as "answer", q.answered_at as "answeredAt"
            from product_questions q join catalog_products p on p.id = q.product_id
            where q.account_id = ? order by q.created_at, q.id
            """, accountId);
    }

    /**
     * Never-published questions (pending/rejected) are personal data without a purpose and are
     * deleted. Published or hidden Q&amp;A text stays for other shoppers but loses the account link
     * and shows "Müşteri".
     */
    public static void erase(JdbcTemplate jdbc, long accountId) {
        jdbc.update("delete from product_questions where account_id = ? and status in ('PENDING', 'REJECTED')",
            accountId);
        jdbc.update("""
            update product_questions set account_id = null, asker_display = ?
            where account_id = ?
            """, ProductQaRules.ANONYMOUS_ASKER, accountId);
    }
}
