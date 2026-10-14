package com.harf29.commerce.account;

import com.harf29.commerce.operations.CustomerAccessEventRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** KVKK data access (export) and erasure of a customer's own account. */
@Service
public class AccountPrivacyService {
    static final String EXPORT_VERSION = "1";

    private final JdbcTemplate jdbc;
    private final CustomerAccountRepository accounts;
    private final CustomerSessionRepository sessions;
    private final AccountRateLimitService rateLimits;
    private final PasswordEncoder passwords;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final CustomerAccessEventRepository accessEvents;
    private final ObjectMapper json;

    public AccountPrivacyService(
        JdbcTemplate jdbc,
        CustomerAccountRepository accounts,
        CustomerSessionRepository sessions,
        AccountRateLimitService rateLimits,
        PasswordEncoder passwords,
        TokenCodec tokens,
        AccountProperties properties,
        CustomerAccessEventRepository accessEvents,
        ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.sessions = sessions;
        this.rateLimits = rateLimits;
        this.passwords = passwords;
        this.tokens = tokens;
        this.properties = properties;
        this.accessEvents = accessEvents;
        this.json = json;
    }

    /**
     * Personal data of the caller only. Deliberately excludes password/session/token hashes,
     * internal staff notes, staff identities and anything belonging to other customers.
     */
    @Transactional
    public Map<String, Object> export(long accountId, String clientKey) {
        rateLimits.consume("data-export", "acct:" + accountId, properties.getExportMaxAttempts());
        rateLimits.consume("data-export-ip", clientKey, properties.getExportMaxAttempts() * 4);

        CustomerAccount account = accounts.findById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new AccountAuthenticationException("Invalid session."));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("exportVersion", EXPORT_VERSION);
        result.put("generatedAt", OffsetDateTime.now(java.time.ZoneOffset.UTC));
        result.put("account", jdbc.queryForMap("""
            select id, email, email_verified_at as "emailVerifiedAt",
                   full_name as "fullName", phone, created_at as "createdAt"
            from customer_accounts where id = ?
            """, account.id()));
        // Pending e-mail change metadata only; confirm/cancel tokens (hashes) are never exported.
        result.put("pendingEmailChange", jdbc.queryForList("""
            select new_email as "newEmail", requested_at as "requestedAt", expires_at as "expiresAt"
            from customer_email_changes
            where account_id = ? and status = 'PENDING' and expires_at > now()
            """, accountId).stream().findFirst().orElse(null));
        result.put("addresses", jdbc.queryForList("""
            select id, label, recipient_name as "recipientName", phone,
                   address_line1 as "addressLine1", address_line2 as "addressLine2",
                   district, city, postal_code as "postalCode", country_code as "countryCode",
                   is_default_shipping as "defaultShipping", is_default_billing as "defaultBilling",
                   created_at as "createdAt"
            from customer_addresses where account_id = ? order by id
            """, accountId));
        result.put("favorites", jdbc.queryForList("""
            select p.slug as "productSlug", p.name as "productName", f.created_at as "addedAt"
            from customer_favorites f join catalog_products p on p.id = f.product_id
            where f.account_id = ? order by f.created_at, p.slug
            """, accountId));
        result.put("stockAlerts", jdbc.queryForList("""
            select s.sku_code as "skuCode", p.slug as "productSlug", p.name as "productName",
                   a.status, a.created_at as "createdAt", a.notified_at as "notifiedAt",
                   a.cancelled_at as "cancelledAt"
            from stock_alert_subscriptions a
            join catalog_skus s on s.id = a.sku_id
            join catalog_products p on p.id = s.product_id
            where a.account_id = ? order by a.created_at, a.id
            """, accountId));
        result.put("priceAlerts", jdbc.queryForList("""
            select s.sku_code as "skuCode", p.slug as "productSlug", p.name as "productName",
                   a.status, a.target_price as "targetPrice", a.price_at_subscription as "priceAtSubscription",
                   a.notified_price as "notifiedPrice", a.created_at as "createdAt",
                   a.notified_at as "notifiedAt", a.cancelled_at as "cancelledAt"
            from price_alert_subscriptions a
            join catalog_skus s on s.id = a.sku_id
            join catalog_products p on p.id = s.product_id
            where a.account_id = ? order by a.created_at, a.id
            """, accountId));
        result.put("productQuestions", com.harf29.commerce.productqa.ProductQaPrivacy.export(jdbc, accountId));
        result.put("productReviews", com.harf29.commerce.productreview.ProductReviewPrivacy.export(jdbc, accountId));
        // Address and invoice/billing snapshots are personal data still stored with the order record.
        result.put("orders", parseJson(jdbc.queryForList("""
            select order_key as "orderKey", status, fulfilment_status as "fulfilmentStatus",
                   currency, grand_total as "grandTotal", coupon_code as "couponCode",
                   shipping_method as "shippingMethod",
                   shipping_address_snapshot::text as "shippingAddress",
                   billing_address_snapshot::text as "billingAddress",
                   billing_profile_snapshot::text as "billingProfile",
                   terms_version as "termsVersion", terms_accepted_at as "termsAcceptedAt",
                   paid_at as "paidAt", created_at as "createdAt"
            from commerce_orders where account_id = ? order by created_at, id
            """, accountId), "shippingAddress", "billingAddress", "billingProfile"));
        // Metadata of the customer's own issued documents only; never the files themselves.
        result.put("invoiceDocuments", jdbc.queryForList("""
            select o.order_key as "orderKey", d.kind, d.status, d.document_number as "documentNumber",
                   d.ettn::text as "ettn", d.issued_at as "issuedAt", d.created_at as "createdAt"
            from invoice_documents d join commerce_orders o on o.id = d.order_id
            where o.account_id = ? order by d.created_at, d.id
            """, accountId));
        result.put("checkoutDrafts", parseJson(jdbc.queryForList("""
            select step, shipping_address_id as "shippingAddressId", billing_address_id as "billingAddressId",
                   shipping_method as "shippingMethod", coupon_code as "couponCode",
                   billing_profile_snapshot::text as "billingProfile",
                   terms_version as "termsVersion", terms_accepted_at as "termsAcceptedAt",
                   created_at as "createdAt", updated_at as "updatedAt"
            from checkout_drafts where account_id = ? order by id
            """, accountId), "billingProfile"));
        result.put("returnRequests", jdbc.queryForList("""
            select r.return_key as "returnKey", o.order_key as "orderKey", r.reason,
                   r.customer_comment as "customerComment", r.status, r.created_at as "createdAt"
            from return_requests r join commerce_orders o on o.id = r.order_id
            where o.account_id = ? order by r.created_at, r.id
            """, accountId));
        List<Map<String, Object>> consents = jdbc.queryForList("""
            select 'ORDER_TERMS' as "type", terms_version as "version",
                   terms_accepted_at as "acceptedAt", order_key as "orderKey"
            from commerce_orders where account_id = ? order by terms_accepted_at, id
            """, accountId);
        result.put("consents", consents);

        accessEvents.record(accountId, tokens.sha256(account.email()), "DATA_EXPORTED", null);
        return result;
    }

    private List<Map<String, Object>> parseJson(List<Map<String, Object>> rows, String... keys) {
        for (Map<String, Object> row : rows) {
            for (String key : keys) {
                if (row.get(key) instanceof String text) {
                    row.put(key, json.readTree(text));
                }
            }
        }
        return rows;
    }

    /**
     * Erases the account. Orders, order lines, invoice data and snapshots are retained unchanged
     * for legal/accounting retention; only the link to a login identity is removed.
     */
    @Transactional
    public void delete(long accountId, String password, String clientKey) {
        rateLimits.consume("account-delete", "acct:" + accountId, properties.getDeleteMaxAttempts());
        rateLimits.consume("account-delete-ip", clientKey, properties.getDeleteMaxAttempts() * 4);

        CustomerAccount account = accounts.lockById(accountId)
            .filter(found -> "ACTIVE".equals(found.status()))
            .orElseThrow(() -> new AccountAuthenticationException("Invalid session."));
        if (password == null || !passwords.matches(password, account.passwordHash())) {
            throw new AccountReauthenticationException("Parola hatalı.");
        }

        String blocker = blocker(accountId);
        if (blocker != null) throw new AccountConflictException(blocker);

        sessions.revokeAll(accountId);
        jdbc.update("delete from customer_account_tokens where account_id = ?", accountId);
        jdbc.update("delete from customer_favorites where account_id = ?", accountId);
        jdbc.update("delete from customer_addresses where account_id = ?", accountId);
        com.harf29.commerce.productqa.ProductQaPrivacy.erase(jdbc, accountId);
        com.harf29.commerce.productreview.ProductReviewPrivacy.erase(jdbc, accountId);
        eraseCartsAndDrafts(accountId);
        eraseOptionalAccountTables(accountId);

        String placeholder = "deleted-" + UUID.randomUUID().toString().replace("-", "") + "@deleted.invalid";
        jdbc.update("""
            update notification_outbox
            set recipient_email = ?, payload = '{}'::jsonb, last_error = null,
                status = case when status in ('PENDING', 'RETRY', 'PROCESSING', 'UNKNOWN_DELIVERY') then 'DEAD' else status end,
                updated_at = now()
            where account_id = ?
            """, placeholder, accountId);
        jdbc.update("delete from customer_access_events where account_id = ?", accountId);
        accounts.anonymize(accountId, placeholder, passwords.encode(UUID.randomUUID().toString()));
        accessEvents.record(accountId, tokens.sha256(placeholder), "ACCOUNT_DELETED", null);
        rateLimits.clear("account-delete", "acct:" + accountId);
    }

    /** Null when deletable, otherwise a user-facing reason. */
    private String blocker(long accountId) {
        Long openOrders = jdbc.queryForObject("""
            select count(*) from commerce_orders
            where account_id = ?
              and (
                status in ('AWAITING_PAYMENT', 'PAYMENT_REVIEW')
                or (status = 'PAID' and fulfilment_status not in ('DELIVERED', 'CANCELLED'))
              )
            """, Long.class, accountId);
        if (openOrders != null && openOrders > 0) {
            return "Ödemesi bekleyen, incelenen veya henüz teslim edilmemiş siparişlerin var. "
                + "Siparişler tamamlandıktan veya iptal edildikten sonra hesabını silebilirsin.";
        }
        Long openReturns = jdbc.queryForObject("""
            select count(*) from return_requests r join commerce_orders o on o.id = r.order_id
            where o.account_id = ? and r.status in ('SUBMITTED', 'APPROVED')
            """, Long.class, accountId);
        if (openReturns != null && openReturns > 0) {
            // RECEIVED is terminal today (no refund flow); order/return snapshots are retained for it.
            return "Henüz sonuçlanmamış (inceleniyor veya ürün bekleniyor) bir iade talebin var. "
                + "Talep sonuçlandıktan sonra hesabını silebilirsin.";
        }
        return null;
    }

    private void eraseCartsAndDrafts(long accountId) {
        jdbc.update("""
            delete from commerce_cart_items
            where cart_id in (select id from commerce_carts where customer_account_id = ?)
            """, accountId);
        // Drafts referenced by an order are part of the retained order record.
        jdbc.update("""
            delete from checkout_drafts d
            where d.account_id = ?
              and not exists (select 1 from commerce_orders o where o.checkout_draft_id = d.id)
            """, accountId);
        jdbc.update("""
            delete from commerce_carts c
            where c.customer_account_id = ?
              and not exists (select 1 from checkout_drafts d where d.cart_id = c.id)
            """, accountId);
        jdbc.update("""
            update commerce_carts set status = 'ABANDONED', updated_at = now()
            where customer_account_id = ? and status = 'OPEN'
            """, accountId);
    }

    /** Back-in-stock subscriptions (V21) belong to the account and are removed with it. */
    private void eraseOptionalAccountTables(long accountId) {
        jdbc.update("delete from stock_alert_subscriptions where account_id = ?", accountId);
        jdbc.update("delete from price_alert_subscriptions where account_id = ?", accountId);
        // Internal support notes (V26) may contain personal data; removed outright, soft-deleted ones included.
        jdbc.update("delete from customer_support_notes where account_id = ?", accountId);
        jdbc.update("delete from customer_email_changes where account_id = ?", accountId);
    }
}
