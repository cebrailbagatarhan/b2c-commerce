package com.harf29.commerce.checkout;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CheckoutDraftRepository {
    private final JdbcTemplate jdbc;

    public CheckoutDraftRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Draft> lock(long accountId) {
        List<Draft> rows = jdbc.query("""
            select id, account_id, cart_id, shipping_address_id, billing_address_id,
                   shipping_method, coupon_code, terms_version, terms_accepted_at,
                   quote_fingerprint, quoted_grand_total, step, expires_at,
                   created_at, updated_at
            from checkout_drafts
            where account_id = ? and closed_at is null
            for update
            """, this::map, accountId);
        return rows.stream().findFirst();
    }

    public Optional<Draft> find(long accountId) {
        List<Draft> rows = jdbc.query("""
            select id, account_id, cart_id, shipping_address_id, billing_address_id,
                   shipping_method, coupon_code, terms_version, terms_accepted_at,
                   quote_fingerprint, quoted_grand_total, step, expires_at,
                   created_at, updated_at
            from checkout_drafts
            where account_id = ? and closed_at is null
            """, this::map, accountId);
        return rows.stream().findFirst();
    }

    public Optional<Draft> findById(long draftId) {
        List<Draft> rows = jdbc.query("""
            select id, account_id, cart_id, shipping_address_id, billing_address_id,
                   shipping_method, coupon_code, terms_version, terms_accepted_at,
                   quote_fingerprint, quoted_grand_total, step, expires_at,
                   created_at, updated_at
            from checkout_drafts
            where id = ?
            """, this::map, draftId);
        return rows.stream().findFirst();
    }

    public void close(long draftId, OffsetDateTime closedAt) {
        jdbc.update("""
            update checkout_drafts
            set closed_at = coalesce(closed_at, ?), updated_at = now()
            where id = ?
            """, closedAt, draftId);
    }

    public Draft create(long accountId, long cartId, OffsetDateTime expiresAt) {
        return jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, expires_at)
            values (?, ?, ?)
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, accountId, cartId, expiresAt);
    }

    public Draft reset(long accountId, long cartId, OffsetDateTime expiresAt) {
        return jdbc.queryForObject("""
            update checkout_drafts
            set cart_id = ?,
                shipping_address_id = null,
                billing_address_id = null,
                billing_profile_snapshot = null,
                shipping_method = null,
                coupon_code = null,
                terms_version = null,
                terms_accepted_at = null,
                quote_fingerprint = null,
                quoted_grand_total = null,
                step = 'ADDRESS',
                expires_at = ?,
                updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, cartId, expiresAt, accountId);
    }

    public Draft touch(long accountId, OffsetDateTime expiresAt) {
        return jdbc.queryForObject("""
            update checkout_drafts
            set expires_at = ?, updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, expiresAt, accountId);
    }

    public Draft saveAddresses(
        long accountId,
        long shippingAddressId,
        long billingAddressId,
        OffsetDateTime expiresAt
    ) {
        return jdbc.queryForObject("""
            update checkout_drafts
            set shipping_address_id = ?,
                billing_address_id = ?,
                shipping_method = null,
                coupon_code = null,
                terms_version = null,
                terms_accepted_at = null,
                quote_fingerprint = null,
                quoted_grand_total = null,
                step = 'DELIVERY',
                expires_at = ?,
                updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, shippingAddressId, billingAddressId, expiresAt, accountId);
    }

    public Draft saveDelivery(
        long accountId,
        String shippingMethod,
        String couponCode,
        String quoteFingerprint,
        BigDecimal quotedGrandTotal,
        OffsetDateTime expiresAt
    ) {
        return jdbc.queryForObject("""
            update checkout_drafts
            set shipping_method = ?,
                coupon_code = ?,
                terms_version = null,
                terms_accepted_at = null,
                quote_fingerprint = ?,
                quoted_grand_total = ?,
                step = 'PAYMENT',
                expires_at = ?,
                updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """,
            this::map,
            shippingMethod,
            emptyToNull(couponCode),
            quoteFingerprint,
            quotedGrandTotal,
            expiresAt,
            accountId
        );
    }

    public Draft refreshQuote(
        long accountId,
        String quoteFingerprint,
        BigDecimal quotedGrandTotal,
        boolean clearTerms,
        OffsetDateTime expiresAt
    ) {
        if (clearTerms) {
            return jdbc.queryForObject("""
                update checkout_drafts
                set quote_fingerprint = ?,
                    quoted_grand_total = ?,
                    terms_version = null,
                    terms_accepted_at = null,
                    expires_at = ?,
                    updated_at = now()
                where account_id = ? and closed_at is null
                returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                          shipping_method, coupon_code, terms_version, terms_accepted_at,
                          quote_fingerprint, quoted_grand_total, step, expires_at,
                          created_at, updated_at
                """, this::map, quoteFingerprint, quotedGrandTotal, expiresAt, accountId);
        }
        return jdbc.queryForObject("""
            update checkout_drafts
            set quote_fingerprint = ?,
                quoted_grand_total = ?,
                expires_at = ?,
                updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, quoteFingerprint, quotedGrandTotal, expiresAt, accountId);
    }

    public Draft acceptTerms(
        long accountId,
        String termsVersion,
        OffsetDateTime acceptedAt,
        OffsetDateTime expiresAt
    ) {
        return jdbc.queryForObject("""
            update checkout_drafts
            set terms_version = ?,
                terms_accepted_at = ?,
                expires_at = ?,
                updated_at = now()
            where account_id = ? and closed_at is null
            returning id, account_id, cart_id, shipping_address_id, billing_address_id,
                      shipping_method, coupon_code, terms_version, terms_accepted_at,
                      quote_fingerprint, quoted_grand_total, step, expires_at,
                      created_at, updated_at
            """, this::map, termsVersion, acceptedAt, expiresAt, accountId);
    }

    private Draft map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Draft(
            rs.getLong("id"),
            rs.getLong("account_id"),
            rs.getLong("cart_id"),
            (Long) rs.getObject("shipping_address_id"),
            (Long) rs.getObject("billing_address_id"),
            rs.getString("shipping_method"),
            rs.getString("coupon_code"),
            rs.getString("terms_version"),
            rs.getObject("terms_accepted_at", OffsetDateTime.class),
            rs.getString("quote_fingerprint"),
            rs.getBigDecimal("quoted_grand_total"),
            rs.getString("step"),
            rs.getObject("expires_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public record Draft(
        long id,
        long accountId,
        long cartId,
        Long shippingAddressId,
        Long billingAddressId,
        String shippingMethod,
        String couponCode,
        String termsVersion,
        OffsetDateTime termsAcceptedAt,
        String quoteFingerprint,
        BigDecimal quotedGrandTotal,
        String step,
        OffsetDateTime expiresAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
