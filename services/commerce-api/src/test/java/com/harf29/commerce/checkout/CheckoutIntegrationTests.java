package com.harf29.commerce.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CheckoutIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("cart.cookie-name", () -> "29harf_cart");
        registry.add("cart.cookie-secure", () -> "false");
        registry.add("checkout.terms-version", () -> "terms-test-v1");
        registry.add("checkout.draft-ttl-hours", () -> "24");
        registry.add("account.coupon-failure-max-attempts", () -> "3");
        registry.add("account.coupon-failure-account-max-attempts", () -> "3");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from pricing_coupons");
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
        seedProduct();
    }

    @Test
    void checkoutRequiresSessionCsrfRequotesAndExpiresDraft() throws Exception {
        mvc.perform(get("/api/v1/checkout"))
            .andExpect(status().isUnauthorized());

        Session session = registerVerifyAndLogin(
            "checkout-user@example.test",
            "CheckoutPass-123"
        );
        long addressId = createAddress(session);

        mvc.perform(
            post("/api/v1/cart/items")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new CartItem("CHECKOUT-SKU-1", 1)))
        ).andExpect(status().isOk());

        MvcResult initial = mvc.perform(
            get("/api/v1/checkout").cookie(sessionCookie(session))
        ).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(initial.getResponse().getContentAsString())
            .path("step").asText()).isEqualTo("ADDRESS");

        mvc.perform(
            put("/api/v1/checkout/addresses")
                .cookie(sessionCookie(session))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressSelection(addressId, addressId)))
        ).andExpect(status().isForbidden());

        MvcResult addressed = mvc.perform(
            put("/api/v1/checkout/addresses")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressSelection(addressId, addressId)))
        ).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(addressed.getResponse().getContentAsString())
            .path("step").asText()).isEqualTo("DELIVERY");

        MvcResult delivered = mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", null)))
        ).andExpect(status().isOk()).andReturn();

        JsonNode delivery = json.readTree(delivered.getResponse().getContentAsString());
        assertThat(delivery.path("step").asText()).isEqualTo("PAYMENT");
        assertThat(delivery.path("quote").path("grandTotal").decimalValue())
            .isEqualByComparingTo("179.90");
        assertThat(delivery.path("termsConfigured").asBoolean()).isTrue();
        assertThat(delivery.path("paymentProviderReady").asBoolean()).isFalse();

        MvcResult accepted = mvc.perform(
            post("/api/v1/checkout/terms")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TermsAcceptance("terms-test-v1", true)))
        ).andExpect(status().isOk()).andReturn();

        JsonNode acceptedJson = json.readTree(accepted.getResponse().getContentAsString());
        assertThat(acceptedJson.path("termsAccepted").asBoolean()).isTrue();
        assertThat(acceptedJson.path("readyForPayment").asBoolean()).isTrue();
        assertThat(acceptedJson.path("paymentProviderReady").asBoolean()).isFalse();

        jdbc.update("update customer_addresses set address_line1 = 'Changed after consent' where id = ?", addressId);
        MvcResult addressChanged = mvc.perform(get("/api/v1/checkout").cookie(sessionCookie(session)))
            .andExpect(status().isOk()).andReturn();
        JsonNode addressChangedJson = json.readTree(addressChanged.getResponse().getContentAsString());
        assertThat(addressChangedJson.path("quoteChanged").asBoolean()).isTrue();
        assertThat(addressChangedJson.path("termsAccepted").asBoolean()).isFalse();
        assertThat(addressChangedJson.path("readyForPayment").asBoolean()).isFalse();
        // Reaccept, then change VAT without changing the gross price.
        mvc.perform(post("/api/v1/checkout/terms")
            .cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new TermsAcceptance("terms-test-v1", true))))
            .andExpect(status().isOk());
        jdbc.update("update catalog_skus set vat_rate = 10 where sku_code = 'CHECKOUT-SKU-1'");
        MvcResult taxChanged = mvc.perform(get("/api/v1/checkout").cookie(sessionCookie(session)))
            .andExpect(status().isOk()).andReturn();
        JsonNode taxChangedJson = json.readTree(taxChanged.getResponse().getContentAsString());
        assertThat(taxChangedJson.path("quoteChanged").asBoolean()).isTrue();
        assertThat(taxChangedJson.path("termsAccepted").asBoolean()).isFalse();

        jdbc.update("""
            update catalog_skus
            set public_price = 120.00, updated_at = now()
            where sku_code = 'CHECKOUT-SKU-1'
            """);

        MvcResult changed = mvc.perform(
            get("/api/v1/checkout").cookie(sessionCookie(session))
        ).andExpect(status().isOk()).andReturn();

        JsonNode changedJson = json.readTree(changed.getResponse().getContentAsString());
        assertThat(changedJson.path("quoteChanged").asBoolean()).isTrue();
        assertThat(changedJson.path("termsAccepted").asBoolean()).isFalse();
        assertThat(changedJson.path("previousQuotedGrandTotal").decimalValue())
            .isEqualByComparingTo("179.90");
        assertThat(changedJson.path("quote").path("grandTotal").decimalValue())
            .isEqualByComparingTo("199.90");

        jdbc.update("""
            update checkout_drafts
            set expires_at = now() - interval '1 minute', billing_profile_snapshot = '{"type":"BUSINESS","companyName":"Expired","taxOffice":"Test","taxId":"1234567890"}'::jsonb
            where account_id = (
                select id from customer_accounts where email = 'checkout-user@example.test'
            )
            """);

        MvcResult expired = mvc.perform(
            get("/api/v1/checkout").cookie(sessionCookie(session))
        ).andExpect(status().isOk()).andReturn();

        JsonNode expiredJson = json.readTree(expired.getResponse().getContentAsString());
        assertThat(expiredJson.path("step").asText()).isEqualTo("ADDRESS");
        assertThat(expiredJson.path("shippingAddressId").isNull()).isTrue();
        assertThat(expiredJson.path("termsAccepted").asBoolean()).isFalse();
        assertThat(expiredJson.path("billingProfile").path("type").asText()).isEqualTo("INDIVIDUAL");
        assertThat(expiredJson.path("billingProfile").path("taxId").isNull()).isTrue();
    }

    @Test
    void checkoutRejectsAnotherCustomersAddress() throws Exception {
        Session owner = registerVerifyAndLogin("owner@example.test", "OwnerPass-123");
        long ownerAddressId = createAddress(owner);

        Session attacker = registerVerifyAndLogin("other@example.test", "OtherPass-123");
        mvc.perform(
            post("/api/v1/cart/items")
                .cookie(sessionCookie(attacker), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new CartItem("CHECKOUT-SKU-1", 1)))
        ).andExpect(status().isOk());

        mvc.perform(
            put("/api/v1/checkout/addresses")
                .cookie(sessionCookie(attacker), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressSelection(ownerAddressId, ownerAddressId)))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void invalidCouponGuessesOnDeliveryAreRateLimitedButCouponlessAreNot() throws Exception {
        Session session = registerVerifyAndLogin("coupon-guess@example.test", "CheckoutPass-123");
        long addressId = createAddress(session);
        mvc.perform(
            post("/api/v1/cart/items")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new CartItem("CHECKOUT-SKU-1", 1)))
        ).andExpect(status().isOk());
        mvc.perform(
            put("/api/v1/checkout/addresses")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressSelection(addressId, addressId)))
        ).andExpect(status().isOk());

        for (int i = 0; i < 3; i++) {
            mvc.perform(
                put("/api/v1/checkout/delivery")
                    .cookie(sessionCookie(session), csrfCookie())
                    .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(new DeliverySelection("STANDARD", "GUESS" + i)))
            ).andExpect(status().isConflict());
        }
        MvcResult limited = mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", "GUESS99")))
        ).andExpect(status().isTooManyRequests()).andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();

        mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", null)))
        ).andExpect(status().isOk());
    }

    private long createAddress(Session session) throws Exception {
        MvcResult created = mvc.perform(
            post("/api/v1/account/addresses")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "label":"Ev",
                      "recipientName":"Checkout Kullanıcı",
                      "phone":"+90 555 000 0012",
                      "addressLine1":"Checkout Mahallesi 12",
                      "district":"Konak",
                      "city":"İzmir",
                      "postalCode":"35000",
                      "defaultShipping":true,
                      "defaultBilling":true
                    }
                    """)
        ).andExpect(status().isCreated()).andReturn();
        return json.readTree(created.getResponse().getContentAsString()).path("id").asLong();
    }

    private Session registerVerifyAndLogin(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(
            post("/api/v1/account/register")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isCreated()).andReturn();

        String verification = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(verification)))
        ).andExpect(status().isOk());

        MvcResult login = mvc.perform(
            post("/api/v1/account/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isOk()).andReturn();

        return new Session(cookieValue(login, "29harf_session"));
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        String prefix = name + "=";
        int start = setCookie.indexOf(prefix);
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += prefix.length();
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "n12-fixed-csrf-token-for-checkout-integration";
    }

    private void seedProduct() {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('checkout-brand', 'Checkout Brand', 'ERP-CHECKOUT-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('checkout-category', 'Checkout Category', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values (
                'ERP-CHECKOUT-P-1', 'checkout-product', ?, 'Checkout Product',
                'Checkout integration test', true, 'PUBLISHED',
                now() - interval '1 minute', 1
            )
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ERP-CHECKOUT-SKU-1', 'CHECKOUT-SKU-1', 'default',
                    '8690000012001', 'AD', 'TRY', 20.00, 100.00, 10.000, true, 1)
            """, product);
    }

    private record CartItem(String skuCode, int quantity) {}
    private record AddressSelection(long shippingAddressId, long billingAddressId) {}
    private record DeliverySelection(String shippingMethod, String couponCode) {}
    private record TermsAcceptance(String termsVersion, boolean accepted) {}
    private record Credentials(String email, String password) {}
    private record TokenPayload(String token) {}
    private record Session(String token) {}
}
