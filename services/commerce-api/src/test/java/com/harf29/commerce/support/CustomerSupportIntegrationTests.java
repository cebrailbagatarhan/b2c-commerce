package com.harf29.commerce.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.account.AccountPrivacyService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CustomerSupportIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String CSRF = "customer-support-csrf-token";
    static final String PASSWORD = "SupportStrongPass-123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "support-root@example.test");
        registry.add("staff.bootstrap-password", () -> "SupportRootStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_support");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccountPrivacyService privacy;

    Cookie admin, management, support, support2, warehouse;
    long supportId;

    @BeforeEach
    void reset() throws Exception {
        jdbc.update("delete from customer_support_notes");
        jdbc.update("delete from support_canned_replies");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from return_request_events");
        jdbc.update("delete from return_request_lines");
        jdbc.update("delete from return_requests");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from stock_alert_events");
        jdbc.update("delete from stock_alert_subscriptions");
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from customer_access_events");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_accounts where normalized_email like '%@support-test.example'");
        admin = staffCookie("admin", "ADMIN");
        management = staffCookie("management", "MANAGEMENT");
        support = staffCookie("support", "SUPPORT");
        support2 = staffCookie("support2", "SUPPORT");
        warehouse = staffCookie("warehouse", "WAREHOUSE");
        supportId = staffId("support");
    }

    // ---------------------------------------------------------------- timeline

    @Test
    void timelineMergesOneCustomerNewestFirstWithoutSecretsOrOtherCustomers() throws Exception {
        long alice = account("alice@example.test", "Alice Yılmaz");
        long bob = account("bob@example.test", "Bob Kaya");
        jdbc.update("update customer_accounts set password_hash = 'PWHASH-ALICE-SECRET' where id = ?", alice);

        access(alice, "REGISTERED", "2026-09-01T10:00:00Z");
        access(alice, "EMAIL_VERIFIED", "2026-09-01T10:05:00Z");
        for (int i = 0; i < 3; i++) access(alice, "LOGIN_SUCCEEDED", "2026-09-02T09:0" + i + ":00Z");
        access(alice, "LOGIN_FAILED", "2026-09-02T09:10:00Z");
        jdbc.update("update customer_access_events set client_hash = repeat('c', 64) where account_id = ?", alice);

        long order = order(alice, "TL-ALICE-1", "PAID");
        jdbc.update("update commerce_orders set created_at = '2026-09-03T08:00:00Z', paid_at = '2026-09-03T08:01:00Z' where id = ?", order);
        jdbc.update("""
            insert into commerce_shipments(order_id, package_key, carrier_name, tracking_number, status, shipped_at, delivered_at)
            values (?, 'P1', 'Test Kargo', 'TRK123', 'DELIVERED', '2026-09-04T08:00:00Z', '2026-09-05T08:00:00Z')
            """, order);
        long ret = jdbc.queryForObject("""
            insert into return_requests(return_key, order_id, request_key, fingerprint, reason, status)
            values ('RET-ALICE-1', ?, 'rk-1', repeat('f', 64), 'DAMAGED', 'SUBMITTED') returning id
            """, Long.class, order);
        jdbc.update("""
            insert into return_request_events(request_id, status, actor_type, message, created_at)
            values (?, 'SUBMITTED', 'CUSTOMER', 'SECRET-RETURN-COMMENT', '2026-09-06T08:00:00Z')
            """, ret);
        jdbc.update("""
            insert into notification_outbox(event_key, account_id, recipient_email, template_key, payload, status, created_at)
            values ('tl-n-1', ?, 'alice@example.test', 'ORDER_PAID', '{"orderKey":"TL-ALICE-1","secret":"SECRET-BODY"}', 'SENT', '2026-09-07T08:00:00Z')
            """, alice);
        long sku = sku("TL-SKU-1");
        jdbc.update("""
            insert into stock_alert_subscriptions(account_id, sku_id, status, created_at)
            values (?, ?, 'ACTIVE', '2026-09-08T08:00:00Z')
            """, alice, sku);
        queueNote(support, alice, "SECRET-NOTE-BODY-ALICE", null).andExpect(status().isCreated());

        // Bob's data must never appear.
        order(bob, "TL-BOB-1", "PAID");
        access(bob, "REGISTERED", "2026-09-09T08:00:00Z");
        jdbc.update("""
            insert into notification_outbox(event_key, account_id, recipient_email, template_key, payload, status)
            values ('tl-n-bob', ?, 'bob@example.test', 'ORDER_PAID', '{}', 'PENDING')
            """, bob);
        queueNote(support, bob, "SECRET-NOTE-BODY-BOB", null).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/admin/members/" + alice + "/timeline").cookie(warehouse)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/members/" + alice + "/timeline")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/members/999999/timeline").cookie(support)).andExpect(status().isNotFound());

        JsonNode body = timeline(support, alice, 0, 100);
        String raw = body.toString();
        assertThat(raw).doesNotContain("TL-BOB-1", "bob@example.test", "SECRET-", "PWHASH", "ccccc", "TRK123");
        List<String> types = new ArrayList<>();
        List<String> times = new ArrayList<>();
        for (JsonNode item : body.get("items")) {
            types.add(item.get("type").asText());
            times.add(item.get("time").asText());
            assertThat(item.get("summary").asText()).isNotBlank();
        }
        assertThat(body.get("total").asInt()).isEqualTo(types.size());
        assertThat(types).containsExactlyInAnyOrder(
            "ACCOUNT_EVENT", "ACCOUNT_EVENT", "LOGIN_SUMMARY", "ORDER_CREATED", "ORDER_PAID",
            "SHIPMENT_SHIPPED", "SHIPMENT_DELIVERED", "RETURN_EVENT", "NOTIFICATION",
            "STOCK_ALERT_CREATED", "SUPPORT_NOTE");
        // Newest first; the support note (created now) leads.
        assertThat(types.getFirst()).isEqualTo("SUPPORT_NOTE");
        List<java.time.OffsetDateTime> parsed = times.stream().map(java.time.OffsetDateTime::parse).toList();
        for (int i = 1; i < parsed.size(); i++) assertThat(parsed.get(i - 1)).isAfterOrEqualTo(parsed.get(i));
        // Logins are summarised per day, not listed one by one.
        JsonNode login = find(body, "LOGIN_SUMMARY");
        assertThat(login.get("summary").asText()).contains("3 başarılı", "1 başarısız");
        assertThat(find(body, "ORDER_CREATED").get("link").asText()).isEqualTo("/siparisler/TL-ALICE-1");
        assertThat(find(body, "RETURN_EVENT").get("link").asText()).isEqualTo("/iadeler/RET-ALICE-1");
        assertThat(find(body, "NOTIFICATION").get("summary").asText()).contains("gönderildi");

        // Pagination covers every item exactly once.
        Set<String> seen = new HashSet<>();
        int collected = 0;
        for (int page = 0; page < 5; page++) {
            JsonNode part = timeline(management, alice, page, 3);
            assertThat(part.get("total").asInt()).isEqualTo(types.size());
            for (JsonNode item : part.get("items")) {
                collected++;
                seen.add(item.get("type").asText() + "|" + item.get("time").asText() + "|" + item.get("summary").asText());
            }
        }
        assertThat(collected).isEqualTo(types.size());
        assertThat(seen).hasSize(types.size());
        mvc.perform(get("/api/v1/admin/members/" + alice + "/timeline?size=101").cookie(support)).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------- notes

    @Test
    void notesFollowAuthorEditWindowAdminSoftDeleteAndAuditWithoutContent() throws Exception {
        long alice = account("alice@example.test", "Alice");
        long bob = account("bob@example.test", "Bob");
        long bobOrder = order(bob, "NOTE-BOB-1", "PAID");
        String key = UUID.randomUUID().toString();

        MvcResult created = queueNote(support, alice, "İlk görüşme notu SECRET-1", null, key).andExpect(status().isCreated()).andReturn();
        long noteId = body(created).get("id").asLong();
        assertThat(body(created).get("editable").asBoolean()).isTrue();
        // Idempotent replay returns the same note; a different body under the same key conflicts.
        assertThat(body(queueNote(support, alice, "İlk görüşme notu SECRET-1", null, key).andExpect(status().isCreated()).andReturn()).get("id").asLong()).isEqualTo(noteId);
        queueNote(support, alice, "başka metin", null, key).andExpect(status().isConflict());
        assertThat(count("select count(*) from customer_support_notes")).isEqualTo(1);
        // An order of another customer cannot be linked.
        queueNote(support, alice, "x", "NOTE-BOB-1").andExpect(status().isBadRequest());
        assertThat(bobOrder).isPositive();

        // Another staff member cannot edit; the author can.
        mvc.perform(csrf(patch("/api/v1/admin/support-notes/" + noteId), support2, Map.of("body", "ele geçirme"))).andExpect(status().isForbidden());
        mvc.perform(csrf(patch("/api/v1/admin/support-notes/" + noteId), admin, Map.of("body", "yönetici düzenleme"))).andExpect(status().isForbidden());
        MvcResult edited = mvc.perform(csrf(patch("/api/v1/admin/support-notes/" + noteId), support, Map.of("body", "Düzenlenmiş SECRET-2")))
            .andExpect(status().isOk()).andReturn();
        assertThat(body(edited).get("body").asText()).isEqualTo("Düzenlenmiş SECRET-2");
        assertThat(body(edited).get("editedAt").isNull()).isFalse();

        // Listing marks editability per viewer.
        assertThat(notes(support, alice).get(0).get("editable").asBoolean()).isTrue();
        assertThat(notes(support2, alice).get(0).get("editable").asBoolean()).isFalse();

        // After 15 minutes even the author cannot edit.
        jdbc.update("update customer_support_notes set created_at = now() - interval '16 minutes' where id = ?", noteId);
        mvc.perform(csrf(patch("/api/v1/admin/support-notes/" + noteId), support, Map.of("body", "geç kaldı"))).andExpect(status().isConflict());
        assertThat(notes(support, alice).get(0).get("editable").asBoolean()).isFalse();

        // Delete: only ADMIN.
        mvc.perform(csrf(delete("/api/v1/admin/support-notes/" + noteId), support, null)).andExpect(status().isForbidden());
        mvc.perform(csrf(delete("/api/v1/admin/support-notes/" + noteId), management, null)).andExpect(status().isForbidden());
        mvc.perform(csrf(delete("/api/v1/admin/support-notes/" + noteId), admin, null)).andExpect(status().isNoContent());
        mvc.perform(csrf(delete("/api/v1/admin/support-notes/" + noteId), admin, null)).andExpect(status().isNotFound());
        assertThat(notes(support, alice)).isEmpty();
        // Soft delete: row retained with deleter, hidden from timeline.
        assertThat(count("select count(*) from customer_support_notes where id = " + noteId + " and deleted_at is not null and deleted_by_staff_id is not null")).isEqualTo(1);
        assertThat(timeline(support, alice, 0, 50).toString()).doesNotContain("Destek notu");
        mvc.perform(csrf(patch("/api/v1/admin/support-notes/" + noteId), support, Map.of("body", "x"))).andExpect(status().isNotFound());

        // Audit has ids only.
        List<String> metadata = jdbc.queryForList("select metadata::text from staff_audit_events where action like 'SUPPORT_NOTE_%'", String.class);
        assertThat(count("select count(*) from staff_audit_events where action = 'SUPPORT_NOTE_ADDED'")).isEqualTo(1);
        assertThat(count("select count(*) from staff_audit_events where action = 'SUPPORT_NOTE_EDITED'")).isEqualTo(1);
        assertThat(count("select count(*) from staff_audit_events where action = 'SUPPORT_NOTE_DELETED'")).isEqualTo(1);
        assertThat(String.join(" ", metadata)).doesNotContain("SECRET").contains("noteId");

        // Warehouse role has no access to notes at all.
        mvc.perform(get("/api/v1/admin/members/" + alice + "/support-notes").cookie(warehouse)).andExpect(status().isForbidden());
    }

    @Test
    void deletingTheCustomerAccountRemovesNotesAndTheKvkkExportNeverIncludesThem() throws Exception {
        long alice = account("alice@example.test", "Alice");
        queueNote(support, alice, "ALICE-PERSONAL-NOTE", null).andExpect(status().isCreated());
        long second = body(queueNote(support, alice, "ALICE-SECOND-NOTE", null).andExpect(status().isCreated()).andReturn()).get("id").asLong();
        mvc.perform(csrf(delete("/api/v1/admin/support-notes/" + second), admin, null)).andExpect(status().isNoContent());
        long bob = account("bob@example.test", "Bob");
        queueNote(support, bob, "BOB-NOTE", null).andExpect(status().isCreated());

        Map<String, Object> export = privacy.export(alice, "client-1");
        assertThat(json.writeValueAsString(export)).doesNotContain("ALICE-PERSONAL-NOTE", "ALICE-SECOND-NOTE");

        privacy.delete(alice, PASSWORD, "client-1");
        assertThat(count("select count(*) from customer_support_notes where account_id = " + alice)).isZero();
        assertThat(count("select count(*) from customer_support_notes where account_id = " + bob)).isEqualTo(1);
        // The anonymised account cannot receive new notes.
        queueNote(support, alice, "after", null).andExpect(status().isConflict());
    }

    // ----------------------------------------------------------- canned replies

    @Test
    void cannedReplyCrudIsManagementOnlySupportCanUseButNotEdit() throws Exception {
        Map<String, Object> input = Map.of("title", "Kargo bilgisi", "category", "Kargo", "body", "Merhaba {{musteriAdi}}", "active", true);
        mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), support, input)).andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), warehouse, input)).andExpect(status().isForbidden());
        long id = body(mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), management, input)).andExpect(status().isCreated()).andReturn()).get("id").asLong();
        long inactive = body(mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), admin,
            Map.of("title", "Pasif", "category", "Genel", "body", "x", "active", false))).andExpect(status().isCreated()).andReturn()).get("id").asLong();
        mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), admin, Map.of("title", " ", "category", "x", "body", "x"))).andExpect(status().isBadRequest());

        // SUPPORT sees active templates only; managers see all.
        assertThat(list("/api/v1/admin/support/canned-replies", support)).hasSize(1);
        assertThat(list("/api/v1/admin/support/canned-replies", management)).hasSize(2);
        mvc.perform(get("/api/v1/admin/support/canned-replies").cookie(warehouse)).andExpect(status().isForbidden());

        Map<String, Object> update = Map.of("title", "Kargo bilgisi 2", "category", "Kargo", "body", "Yeni {{siparisNo}}", "active", true, "version", 0);
        mvc.perform(csrf(put("/api/v1/admin/support/canned-replies/" + id), support, update)).andExpect(status().isForbidden());
        JsonNode updated = body(mvc.perform(csrf(put("/api/v1/admin/support/canned-replies/" + id), management, update)).andExpect(status().isOk()).andReturn());
        assertThat(updated.get("version").asInt()).isEqualTo(1);
        mvc.perform(csrf(put("/api/v1/admin/support/canned-replies/" + id), admin, update)).andExpect(status().isConflict());

        mvc.perform(csrf(delete("/api/v1/admin/support/canned-replies/" + id), support, null)).andExpect(status().isForbidden());
        mvc.perform(csrf(delete("/api/v1/admin/support/canned-replies/" + inactive), management, null)).andExpect(status().isNoContent());
        mvc.perform(csrf(delete("/api/v1/admin/support/canned-replies/" + inactive), management, null)).andExpect(status().isNotFound());
        assertThat(count("select count(*) from staff_audit_events where action like 'CANNED_REPLY_%'")).isEqualTo(4);
        assertThat(String.join(" ", jdbc.queryForList("select metadata::text from staff_audit_events where action like 'CANNED_REPLY_%'", String.class)))
            .doesNotContain("Merhaba").doesNotContain("Yeni");
    }

    @Test
    void renderingUsesSafeFieldsOnlyEscapesValuesAndLeavesUnknownPlaceholders() throws Exception {
        // A hostile name must not smuggle a placeholder or control characters into the text.
        long alice = account("alice@example.test", "Ayşe {{siparisNo}}\n\u0007Yılmaz");
        long order = order(alice, "RND-1", "PAID");
        jdbc.update("""
            insert into commerce_shipments(order_id, package_key, carrier_name, tracking_number, status)
            values (?, 'P1', 'Kargo', 'TRK-9', 'SHIPPED')
            """, order);
        long id = body(mvc.perform(csrf(post("/api/v1/admin/support/canned-replies"), management, Map.of(
            "title", "Genel", "category", "Genel",
            "body", "Merhaba {{ musteriAdi }}, {{siparisNo}} ({{siparisDurumu}}) takip {{takipNo}} - {{bilinmeyen}} - {{password_hash}} - {{personelAdi}}"
        ))).andExpect(status().isCreated()).andReturn()).get("id").asLong();

        JsonNode rendered = body(mvc.perform(csrf(post("/api/v1/admin/support/canned-replies/" + id + "/render"), support,
            Map.of("orderKey", "RND-1"))).andExpect(status().isOk()).andReturn());
        String text = rendered.get("text").asText();
        assertThat(text).startsWith("Merhaba Ayşe siparisNo Yılmaz, RND-1 (Ödendi) takip TRK-9 - {{bilinmeyen}} - {{password_hash}} - ");
        assertThat(text).doesNotContain("\u0007").doesNotContain("alice@example.test");
        List<String> unresolved = new ArrayList<>();
        rendered.get("unresolved").forEach(n -> unresolved.add(n.asText()));
        assertThat(unresolved).containsExactly("bilinmeyen");

        // Without an order or account, customer/order fields stay unresolved (not guessed).
        JsonNode bare = body(mvc.perform(csrf(post("/api/v1/admin/support/canned-replies/" + id + "/render"), support, Map.of()))
            .andExpect(status().isOk()).andReturn());
        assertThat(bare.get("text").asText()).contains("{{ musteriAdi }}").doesNotContain("Ayşe");
        // A mismatching account/order pair is refused.
        long bob = account("bob@example.test", "Bob");
        mvc.perform(csrf(post("/api/v1/admin/support/canned-replies/" + id + "/render"), support, Map.of("accountId", bob, "orderKey", "RND-1")))
            .andExpect(status().isBadRequest());
        // Inactive templates cannot be rendered.
        jdbc.update("update support_canned_replies set active = false where id = ?", id);
        mvc.perform(csrf(post("/api/v1/admin/support/canned-replies/" + id + "/render"), support, Map.of())).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------- support message

    @Test
    void supportMessageIsQueuedOnceThroughTheOutboxAndAuditedWithoutText() throws Exception {
        long alice = account("alice@example.test", "Alice");
        String key = UUID.randomUUID().toString();
        Map<String, Object> request = Map.of("requestKey", key, "body", "Merhaba, siparişiniz yola çıktı. SECRET-MESSAGE");

        MvcResult first = mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), support, request))
            .andExpect(status().isAccepted()).andReturn();
        assertThat(body(first).get("status").asText()).isEqualTo("PENDING");
        assertThat(body(first).get("duplicate").asBoolean()).isFalse();
        JsonNode second = body(mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), support, request))
            .andExpect(status().isAccepted()).andReturn());
        assertThat(second.get("duplicate").asBoolean()).isTrue();
        assertThat(second.get("notificationId").asLong()).isEqualTo(body(first).get("notificationId").asLong());
        assertThat(count("select count(*) from notification_outbox where template_key = 'SUPPORT_MESSAGE' and account_id = " + alice)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select recipient_email from notification_outbox where template_key = 'SUPPORT_MESSAGE'", String.class))
            .isEqualTo("alice@example.test");

        // Same key, different text conflicts; another staff member cannot reuse the key either.
        mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), support, Map.of("requestKey", key, "body", "başka")))
            .andExpect(status().isConflict());
        mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), support2, request)).andExpect(status().isConflict());
        mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), warehouse, request)).andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/v1/admin/members/" + alice + "/support-messages"), support,
            Map.of("requestKey", "not-a-uuid", "body", "x"))).andExpect(status().isBadRequest());

        // Audited once, ids only.
        assertThat(count("select count(*) from staff_audit_events where action = 'SUPPORT_MESSAGE_QUEUED'")).isEqualTo(1);
        String meta = jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'SUPPORT_MESSAGE_QUEUED'", String.class);
        assertThat(meta).contains("notificationId").doesNotContain("SECRET");
        // Shows up in the timeline as a queued notification, without the body.
        String tl = timeline(support, alice, 0, 20).toString();
        assertThat(tl).contains("Müşteri hizmetleri mesajı e-postası kuyrukta").doesNotContain("SECRET");

        // Deleted accounts cannot be messaged.
        long gone = account("gone@example.test", "Gone");
        jdbc.update("update customer_accounts set status = 'DELETED' where id = ?", gone);
        mvc.perform(csrf(post("/api/v1/admin/members/" + gone + "/support-messages"), support,
            Map.of("requestKey", UUID.randomUUID().toString(), "body", "x"))).andExpect(status().isConflict());
    }

    // ----------------------------------------------------------------- helpers

    private org.springframework.test.web.servlet.ResultActions queueNote(Cookie who, long accountId, String text, String orderKey) throws Exception {
        return queueNote(who, accountId, text, orderKey, UUID.randomUUID().toString());
    }

    private org.springframework.test.web.servlet.ResultActions queueNote(Cookie who, long accountId, String text, String orderKey, String key) throws Exception {
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("requestKey", key);
        payload.put("body", text);
        if (orderKey != null) payload.put("orderKey", orderKey);
        return mvc.perform(csrf(post("/api/v1/admin/members/" + accountId + "/support-notes"), who, payload));
    }

    private JsonNode timeline(Cookie who, long accountId, int page, int size) throws Exception {
        return body(mvc.perform(get("/api/v1/admin/members/" + accountId + "/timeline?page=" + page + "&size=" + size).cookie(who))
            .andExpect(status().isOk()).andReturn());
    }

    private JsonNode notes(Cookie who, long accountId) throws Exception {
        return body(mvc.perform(get("/api/v1/admin/members/" + accountId + "/support-notes").cookie(who)).andExpect(status().isOk()).andReturn());
    }

    private List<JsonNode> list(String url, Cookie who) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        body(mvc.perform(get(url).cookie(who)).andExpect(status().isOk()).andReturn()).forEach(out::add);
        return out;
    }

    private JsonNode find(JsonNode timeline, String type) {
        for (JsonNode item : timeline.get("items")) if (type.equals(item.get("type").asText())) return item;
        throw new AssertionError("missing " + type);
    }

    private JsonNode body(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        return content.isEmpty() ? json.createObjectNode() : json.readTree(content);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder, Cookie session, Object payload) throws Exception {
        builder.cookie(session, new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF);
        if (payload != null) builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
        return builder;
    }

    private long account(String email, String fullName) {
        return jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at, full_name)
            values (?, ?, ?, now(), ?) returning id
            """, Long.class, email, email, passwordEncoder.encode(PASSWORD), fullName);
    }

    private void access(long accountId, String type, String at) {
        jdbc.update("""
            insert into customer_access_events(account_id, email_hash, event_type, created_at)
            values (?, repeat('e', 64), ?, ?::timestamptz)
            """, accountId, type, at);
    }

    private long order(long accountId, String orderKey, String status) {
        Long cartId = jdbc.queryForObject("insert into commerce_carts(customer_account_id, status) values (?, 'ABANDONED') returning id", Long.class, accountId);
        Long draftId = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version, terms_accepted_at,
                quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'terms-v1', now(), repeat('a', 64), 100, 'PAYMENT', now() + interval '1 day', now())
            returning id
            """, Long.class, accountId, cartId);
        return jdbc.queryForObject("""
            insert into commerce_orders(
                order_key, account_id, checkout_draft_id, idempotency_key, status, currency,
                merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot, terms_version,
                terms_accepted_at, quote_fingerprint, reservation_expires_at, paid_at)
            values (?, ?, ?, ?, ?, 'TRY', ?, 0, 0, ?, 0, ?, 'STANDARD', '{}'::jsonb, '{}'::jsonb,
                'terms-v1', now(), repeat('b', 64), now() + interval '15 minutes', now())
            returning id
            """, Long.class, orderKey, accountId, draftId, "idem-" + orderKey, status,
            new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("100.00"));
    }

    private long sku(String code) {
        long product = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, 'Destek Ürünü', 'x', true, 'PUBLISHED', now(), 1, 'ADMIN') returning id
            """, Long.class, "ERP-" + code, "destek-" + code.toLowerCase());
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, ?, 'AD', 'TRY', 20.00, 100.00, 0, true, 1, 'ADMIN') returning id
            """, Long.class, product, "ERP-" + code, code, code.toLowerCase());
    }

    private Cookie staffCookie(String name, String role) throws Exception {
        String email = name + "@support-test.example";
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        MvcResult login = mvc.perform(post("/api/v1/admin/auth/login")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = login.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private long staffId(String name) {
        return jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, name + "@support-test.example");
    }
}
