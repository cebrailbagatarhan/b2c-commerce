package com.harf29.commerce.invoicing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.order.OrderService;
import com.harf29.commerce.payment.FakePaymentGateway;
import com.harf29.commerce.payment.PaymentGateway;
import com.harf29.commerce.payment.RefundService;
import com.harf29.commerce.returns.ReturnService;
import com.harf29.commerce.staff.StaffPrincipal;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Shared fixtures for invoice integration tests: one PostgreSQL container, paid orders, staff and customer sessions. */
@SpringBootTest
@AutoConfigureMockMvc
abstract class InvoiceTestBase {


    static final String SECRET = "test-only-fake-webhook-secret-0123456789abcdef";
    static final String CSRF = "invoice-test-csrf-token";
    static final String PASSWORD = "PayTestPass-12345";
    static final String INDIVIDUAL = "{\"type\":\"INDIVIDUAL\",\"companyName\":null,\"taxOffice\":null,\"taxId\":null}";

    @DynamicPropertySource
    static void commonProperties(DynamicPropertyRegistry registry) {
        registry.add("payment.provider", () -> "fake");
        registry.add("payment.fake.webhook-secret", () -> SECRET);
        registry.add("order-export.provider", () -> "disabled");
        registry.add("invoicing.worker-enabled", () -> "false");
        registry.add("invoicing.max-attempts", () -> "3");
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("cart.cookie-name", () -> "29harf_cart");
        registry.add("cart.cookie-secure", () -> "false");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("checkout.terms-version", () -> "terms-payment-test-v1");
        registry.add("order.reservation-ttl-minutes", () -> "15");
        registry.add("order.reservation-expiry.worker.initial-delay-ms", () -> "3600000");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderService orders;
    @Autowired PaymentGateway paymentGateway;
    @Autowired InvoiceGateway invoiceGateway;
    @Autowired InvoiceWorker worker;
    @Autowired InvoiceDocumentService documents;
    @Autowired InvoiceBillingCorrectionService corrections;
    @Autowired InvoiceProperties invoiceProperties;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired RefundService refunds;
    @Autowired ReturnService returnService;

    private StaffPrincipal refundStaff;

    @BeforeEach
    void cleanAndSeed() {
        if (invoiceGateway instanceof FakeInvoiceGateway fake) fake.reset();
        invoiceProperties.setAutoIssue(false);
        invoiceProperties.setCreditAutoIssue(false);
        refundStaff = null;
        jdbc.update("delete from payment_provider_events");
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_accounts");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("delete from catalog_brands");
        seedProduct("PAY-SKU-1", "100.00", "10.000");
    }

    // ---- helpers ---------------------------------------------------------

    FakeInvoiceGateway fakeProvider() {
        return (FakeInvoiceGateway) invoiceGateway;
    }

    /** Pays an order; {@code profileJson} null leaves the legacy "no billing profile" state. */
    Fixture payOrder(String email, String profileJson) throws Exception {
        return payOrder(email, profileJson, 1);
    }

    Fixture payOrder(String email, String profileJson, int quantity) throws Exception {
        Fixture f = fixture(email, quantity);
        jdbc.update("update commerce_orders set billing_profile_snapshot = ?::jsonb where order_key = ?", profileJson, f.orderKey());
        startAndKey(f);
        byte[] body = eventBody(f, "evt-" + UUID.randomUUID(), "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(body, fake().sign(body, now()))).andExpect(status().isOk());
        return f;
    }

    long orderId(String orderKey) {
        return jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, orderKey);
    }

    void makeDue() {
        jdbc.update("update invoice_documents set next_attempt_at = now() - interval '1 second' where status in ('PENDING', 'FAILED')");
    }

    Map<String, Object> doc(String orderKey) {
        return jdbc.queryForMap("select * from invoice_documents where order_id = ? and kind = 'SALE'", orderId(orderKey));
    }

    long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    long auditCount(String action) {
        return jdbc.queryForObject("select count(*) from staff_audit_events where action = ?", Long.class, action);
    }

    FakePaymentGateway fake() {
        return (FakePaymentGateway) paymentGateway;
    }

    long now() {
        return System.currentTimeMillis() / 1000;
    }

    String orderStatus(String orderKey) {
        return jdbc.queryForObject("select status from commerce_orders where order_key = ?", String.class, orderKey);
    }

    JsonNode readJson(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    JsonNode customerOrder(Fixture f) throws Exception {
        return readJson(mvc.perform(get("/api/v1/account/orders/" + f.orderKey()).cookie(sessionCookie(f.session())))
            .andExpect(status().isOk()).andReturn());
    }

    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder webhook(byte[] body, String signature) {
        var request = post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) request.header(FakePaymentGateway.SIGNATURE_HEADER, signature);
        return request;
    }

    byte[] eventBody(Fixture f, String eventId, String status, String amount, String currency) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("paymentReference", "fakepay_" + attemptKeyOf(f));
        body.put("orderKey", f.orderKey());
        body.put("attemptKey", attemptKeyOf(f));
        body.put("amount", amount);
        body.put("currency", currency);
        body.put("status", status);
        return json.writeValueAsBytes(body);
    }

    String attemptKeyOf(Fixture f) {
        return jdbc.queryForObject("""
            select attempt_key from payment_attempts
            where order_id = (select id from commerce_orders where order_key = ?)
            order by attempt_no desc limit 1
            """, String.class, f.orderKey());
    }

    String startAndKey(Fixture f) throws Exception {
        return readJson(mvc.perform(post("/api/v1/orders/" + f.orderKey() + "/payment")
                .cookie(sessionCookie(f.session()), csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
            .andExpect(status().isOk()).andReturn()).path("paymentAttemptKey").asString();
    }

    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postJson(String url, Cookie staff, Object body) throws Exception {
        return post(url).cookie(staff, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postEmpty(String url, Cookie staff) {
        return post(url).cookie(staff, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF);
    }

    long seedStaff(String email, String password, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(password));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return id;
    }

    Cookie staffLogin(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return new Cookie("29harf_staff", cookieValue(result, "29harf_staff"));
    }

    Cookie staff(String role) throws Exception {
        String email = role.toLowerCase() + "-inv@example.test";
        seedStaff(email, "InvStaffPass-123", role);
        return staffLogin(email, "InvStaffPass-123");
    }

    Fixture fixture(String email) throws Exception {
        return fixture(email, 1);
    }

    Fixture fixture(String email, int quantity) throws Exception {
        Session session = registerVerifyAndLogin(email, PASSWORD);
        long accountId = jdbc.queryForObject("select id from customer_accounts where email = ?", Long.class, email);
        long addressId = createAddress(session);
        mvc.perform(post("/api/v1/cart/items").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("skuCode", "PAY-SKU-1", "quantity", quantity)))).andExpect(status().isOk());
        mvc.perform(put("/api/v1/checkout/addresses").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("shippingAddressId", addressId, "billingAddressId", addressId))))
            .andExpect(status().isOk());
        Map<String, Object> delivery = new LinkedHashMap<>();
        delivery.put("shippingMethod", "STANDARD");
        delivery.put("couponCode", null);
        mvc.perform(put("/api/v1/checkout/delivery").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(delivery))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/checkout/terms").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("termsVersion", "terms-payment-test-v1", "accepted", true))))
            .andExpect(status().isOk());
        var prepared = orders.prepare(accountId, "inv-test-" + UUID.randomUUID());
        return new Fixture(prepared.orderKey(), prepared.grandTotal(), session);
    }

    long createAddress(Session session) throws Exception {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("label", "Ev");
        address.put("recipientName", "Fatura Test Kullanıcı");
        address.put("phone", "+90 555 000 1414");
        address.put("addressLine1", "Fatura Mahallesi 14");
        address.put("addressLine2", null);
        address.put("district", "Konak");
        address.put("city", "İzmir");
        address.put("postalCode", "35000");
        address.put("defaultShipping", true);
        address.put("defaultBilling", true);
        MvcResult created = mvc.perform(post("/api/v1/account/addresses").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(address))).andExpect(status().isCreated()).andReturn();
        return readJson(created).path("id").asLong();
    }

    Session registerVerifyAndLogin(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isCreated()).andReturn();
        String verification = readJson(registered).path("testVerificationToken").asString();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token", verification)))).andExpect(status().isOk());
        MvcResult login = mvc.perform(post("/api/v1/account/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return new Session(cookieValue(login, "29harf_session"));
    }

    String cookieValue(MvcResult result, String name) {
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            if (header.startsWith(name + "=")) {
                int end = header.indexOf(';');
                return header.substring(name.length() + 1, end < 0 ? header.length() : end);
            }
        }
        throw new AssertionError("cookie missing: " + name);
    }

    Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    void seedProduct(String skuCode, String price, String stock) {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('pay-brand', 'Pay Brand', 'ERP-PAY-BRAND') returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('pay-category', 'Pay Category', 1, true) returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values ('ERP-PAY-P-1', 'pay-product', ?, 'Pay Product', 'Invoice integration test',
                    true, 'PUBLISHED', now() - interval '1 minute', 1)
            returning id
            """, Long.class, brand);
        jdbc.update("insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)", product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ERP-PAY-SKU-1', ?, 'default', '8690000014001', 'AD', 'TRY', 20.00, ?, ?, true, 1)
            """, product, skuCode, new BigDecimal(price), new BigDecimal(stock));
    }

    // ---- returns and refunds through the real services (fake payment provider) ----

    /** SUPPORT principal that requests refunds; created once per test. */
    StaffPrincipal refundStaff() {
        if (refundStaff == null) {
            String email = "refund-staff-inv@example.test";
            long id = seedStaff(email, "InvStaffPass-123", "SUPPORT");
            refundStaff = new StaffPrincipal(id, email, new HashSet<>(Set.of("SUPPORT")));
        }
        return refundStaff;
    }

    /** An approved and physically received return request of the customer's paid order. */
    String receivedReturn(Fixture f, String email, Map<Integer, String> quantities) {
        long accountId = jdbc.queryForObject("select id from customer_accounts where email = ?", Long.class, email);
        List<ReturnService.LineInput> lines = new ArrayList<>();
        quantities.forEach((lineNo, qty) -> lines.add(new ReturnService.LineInput(lineNo, new BigDecimal(qty))));
        String returnKey = returnService.create(accountId, f.orderKey(), new ReturnService.CreateInput(
            UUID.randomUUID().toString(), "DAMAGED", "test", lines)).returnKey();
        returnService.transition(returnKey, new ReturnService.Transition(0, "APPROVED", ""), refundStaff().staffId());
        returnService.transition(returnKey, new ReturnService.Transition(1, "RECEIVED", ""), refundStaff().staffId());
        return returnKey;
    }

    /** Requests (and, with the fake payment provider, completes) a refund for a received return. */
    RefundService.RefundView refund(Fixture f, String email, boolean includeShipping, Map<Integer, String> quantities) {
        String returnKey = receivedReturn(f, email, quantities);
        List<RefundService.LineInput> lines = new ArrayList<>();
        quantities.forEach((lineNo, qty) -> lines.add(new RefundService.LineInput(lineNo, new BigDecimal(qty))));
        return refunds.requestForReturn(refundStaff(), returnKey, new RefundService.ReturnRefundInput(
            "req-" + UUID.randomUUID(), includeShipping, null, lines));
    }

    record Fixture(String orderKey, BigDecimal amount, Session session) {}
    record Session(String token) {}
}
