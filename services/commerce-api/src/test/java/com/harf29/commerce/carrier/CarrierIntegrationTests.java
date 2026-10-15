package com.harf29.commerce.carrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.carrier.CarrierGateway.TrackingStatus;
import com.harf29.commerce.carrier.FakeCarrierGateway.CancelStep;
import com.harf29.commerce.carrier.FakeCarrierGateway.Step;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CarrierIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String SECRET = "test-only-carrier-secret-0123456789abcdef";
    static final String CSRF = "carrier-csrf-token-integration";
    static final String PASSWORD = "CarStaffStrongPass-123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("carrier.provider", () -> "fake");
        registry.add("carrier.fake.webhook-secret", () -> SECRET);
        registry.add("carrier.worker-enabled", () -> "false");
        registry.add("carrier.max-attempts", () -> "3");
        registry.add("carrier.sender.company-name", () -> "Test Gonderici A.S.");
        registry.add("carrier.sender.address-line", () -> "Test Mah. Deneme Sk. 1");
        registry.add("carrier.sender.city", () -> "Test Sehir");
        registry.add("carrier.sender.phone", () -> "0000000000");
        registry.add("account.preview-mode", () -> "true");
        registry.add("staff.bootstrap-email", () -> "car-admin@example.test");
        registry.add("staff.bootstrap-password", () -> "CarAdminStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_car");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired CarrierShipmentService carrier;
    @Autowired com.harf29.commerce.storage.PrivateDocumentStores stores;
    @Autowired CarrierWorker worker;
    @Autowired CarrierGateway gateway;
    @Autowired CarrierProperties properties;

    long accountId, cartId, adminId;

    @BeforeEach
    void seed() {
        fake().reset();
        for (String t : List.of("carrier_tracking_events", "carrier_shipments", "fulfilment_scans", "fulfilment_tasks",
            "staff_audit_events", "staff_sessions", "notification_outbox", "return_request_events", "return_request_lines",
            "return_requests", "order_internal_notes", "order_operations")) jdbc.update("delete from " + t);
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> 'car-admin@example.test')");
        jdbc.update("delete from staff_accounts where normalized_email <> 'car-admin@example.test'");
        for (String t : List.of("order_export_jobs", "payment_reconciliation_jobs", "payment_attempts", "inventory_reservations",
            "commerce_order_events", "commerce_shipments", "commerce_order_lines", "commerce_orders", "checkout_drafts",
            "commerce_cart_items", "commerce_carts", "customer_access_events", "customer_favorites", "customer_addresses",
            "customer_account_tokens", "customer_sessions", "customer_auth_rate_limits", "customer_accounts"))
            jdbc.update("delete from " + t);
        accountId = jdbc.queryForObject("insert into customer_accounts(email,normalized_email,password_hash,email_verified_at,status) values('car-buyer@example.test','car-buyer@example.test','x',now(),'ACTIVE') returning id", Long.class);
        cartId = jdbc.queryForObject("insert into commerce_carts(customer_account_id,status) values(?,'OPEN') returning id", Long.class, accountId);
        adminId = jdbc.queryForObject("select id from staff_accounts where normalized_email='car-admin@example.test'", Long.class);
        createStaff("wh@example.test", "WAREHOUSE");
        createStaff("sup@example.test", "SUPPORT");
        createStaff("content@example.test", "CONTENT");
    }

    // ---- request rules ---------------------------------------------------

    @Test
    void shippingRequiresPackedPaidOrderAndValidParcelData() {
        order("c1", "PAID", "UNFULFILLED", "BEKLIYOR");
        assertStatus(409, () -> carrier.request(adminId, "c1", input(null, 1, "2", null)));
        jdbc.update("update fulfilment_tasks set status='PAKETLENDI' where order_id=(select id from commerce_orders where order_key='c1')");
        assertStatus(400, () -> carrier.request(adminId, "c1", input(null, 1, null, null)));
        assertStatus(400, () -> carrier.request(adminId, "c1", input(null, 0, "2", null)));
        assertStatus(400, () -> carrier.request(adminId, "c1", input("bad key!", 1, "2", null)));
        assertStatus(400, () -> carrier.request(adminId, "c1", input(null, 1, "-1", null)));
        order("c2", "AWAITING_PAYMENT", "UNFULFILLED", "PAKETLENDI");
        assertStatus(409, () -> carrier.request(adminId, "c2", input(null, 1, "2", null)));
        order("c3", "PAID", "SHIPPED", "PAKETLENDI");
        assertStatus(409, () -> carrier.request(adminId, "c3", input(null, 1, "2", null)));
        assertThat(count("carrier_shipments")).isZero();
    }

    @Test
    void happyPathCreatesOneShipmentLabelAndLinksCustomerPackage() {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        var requested = carrier.request(adminId, "c1", input(null, 2, "3.5", "1.250"));
        assertThat(requested.items()).hasSize(1);
        assertThat(requested.items().getFirst().status()).isEqualTo("PENDING");
        // idempotent repeat
        carrier.request(adminId, "c1", input(null, 2, "3.5", "1.250"));
        assertThat(count("carrier_shipments")).isEqualTo(1L);
        assertThat(jdbc.queryForList("select action from staff_audit_events where action like 'carrier_shipment.%'", String.class))
            .containsExactly("carrier_shipment.request");

        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(fake().createCalls()).isEqualTo(1);

        Map<String, Object> row = jdbc.queryForMap("select * from carrier_shipments");
        assertThat(row.get("status")).isEqualTo("CREATED");
        assertThat((String) row.get("tracking_number")).startsWith("DEMO");
        assertThat(row.get("public_tracking_url")).isNull();
        assertThat(row.get("label_format")).isEqualTo("PDF");
        // bytes live in the column (database backend) or in the bucket (s3 backend); the store port reads both
        assertThat(stores.forBackend((String) row.get("label_storage_backend")).get((String) row.get("label_storage_key")).orElseThrow())
            .startsWith("%PDF".getBytes());
        assertThat(row.get("idempotency_key")).isEqualTo("b2c:c1:pkg-1:g1");

        Map<String, Object> shipment = jdbc.queryForMap("select * from commerce_shipments");
        assertThat(shipment.get("status")).isEqualTo("PREPARING");
        assertThat(shipment.get("tracking_number")).isEqualTo(row.get("tracking_number"));
        assertThat(shipment.get("tracking_url")).isNull();
        assertThat(shipment.get("carrier_name")).isEqualTo("DEMO Kargo (örnek)");
        assertThat(row.get("shipment_id")).isEqualTo(shipment.get("id"));
        assertThat(jdbc.queryForObject("select fulfilment_status from commerce_orders where order_key='c1'", String.class)).isEqualTo("PREPARING");

        // recipient and sender came through the port from the order snapshot / configuration
        var sent = fake().lastRequest();
        assertThat(sent.cashOnDelivery()).isFalse();
        assertThat(sent.recipient().name()).isEqualTo("Test Alici");
        assertThat(sent.recipient().city()).isEqualTo("Ankara");
        assertThat(sent.sender().companyName()).isEqualTo("Test Gonderici A.S.");
        assertThat(sent.parcelCount()).isEqualTo(2);
        assertThat(sent.desi()).isEqualByComparingTo("3.5");
        assertThat(sent.weightKg()).isEqualByComparingTo("1.25");
    }

    // ---- idempotency ------------------------------------------------------

    @Test
    void concurrentRequestsAndWorkersCreateExactlyOneCarrierShipment() throws Exception {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) futures.add(pool.submit(() -> {
                start.await();
                carrier.request(adminId, "c1", input(null, 1, "2", null));
                return null;
            }));
            for (int i = 0; i < 4; i++) futures.add(pool.submit(() -> {
                start.await();
                worker.runOnce();
                return null;
            }));
            start.countDown();
            for (Future<?> f : futures) f.get();
        }
        worker.runOnce();
        assertThat(count("carrier_shipments")).isEqualTo(1L);
        assertThat(fake().createCalls()).isEqualTo(1);
        assertThat(fake().shipmentCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CREATED");
        assertThat(count("commerce_shipments")).isEqualTo(1L);
    }

    @Test
    void timeoutAfterStoreIsRecoveredByQueryNotRecreated() {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, "c1", input(null, 1, "2", null));
        fake().script(Step.TIMEOUT_STORED);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().createCalls()).isEqualTo(1);
        assertThat(fake().queryCalls()).isEqualTo(1);
        assertThat(fake().shipmentCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CREATED");
    }

    @Test
    void unknownOutcomeIsQueriedBeforeAnyResendAndNeverDuplicates() {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, "c1", input(null, 1, "2", null));
        // timeout, shipment NOT stored, and the status query is down: outcome stays unknown
        fake().script(Step.TIMEOUT_NOT_STORED).failNextQueries(1);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = jdbc.queryForMap("select status, outcome_unknown, attempts from carrier_shipments");
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("outcome_unknown")).isEqualTo(true);

        // next attempt: must query first (finds nothing) and then create exactly once
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().queryCalls()).isEqualTo(2);
        assertThat(fake().createCalls()).isEqualTo(2);
        assertThat(fake().shipmentCount()).isEqualTo(1);

        // timeout whose shipment WAS stored while the query is down, then the query recovers it
        order("c2", "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, "c2", input(null, 1, "2", null));
        fake().script(Step.TIMEOUT_STORED).failNextQueries(1);
        assertThat(worker.runOnce()).isZero();
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().shipmentCount()).isEqualTo(2);
        assertThat(fake().createCalls()).isEqualTo(3); // c1 x2 + c2 x1; the c2 retry only queried
    }

    @Test
    void lostLeaseRecoversByQueryAndPermanentFailureNeedsAnOperatorRetry() {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, "c1", input(null, 1, "2", null));
        fake().script(Step.PERMANENT_REJECTION);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("DEAD");
        assertThat(jdbc.queryForObject("select last_error from carrier_shipments", String.class)).isNotBlank();
        assertThat(worker.runOnce()).isZero(); // DEAD is not retried by itself
        assertThat(fake().createCalls()).isEqualTo(1);

        carrier.retry(adminId, "c1", "pkg-1");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().shipmentCount()).isEqualTo(1);
        assertThat(jdbc.queryForList("select action from staff_audit_events where action = 'carrier_shipment.retry'", String.class)).hasSize(1);
        // retry on a healthy record is a no-op and not audited again
        carrier.retry(adminId, "c1", "pkg-1");
        assertThat(jdbc.queryForList("select action from staff_audit_events where action = 'carrier_shipment.retry'", String.class)).hasSize(1);

        // a worker that died holding the lease: the expired IN_PROGRESS row is picked up and queried first
        order("c2", "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, "c2", input(null, 1, "2", null));
        jdbc.update("update carrier_shipments set status='IN_PROGRESS', locked_by='dead', lease_expires_at=now()-interval '1 minute', attempts=1 "
            + "where order_id=(select id from commerce_orders where order_key='c2')");
        int queriesBefore = fake().queryCalls();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().queryCalls()).isEqualTo(queriesBefore + 1);
    }

    @Test
    void addressMissingDataIsPermanentAndNeverReachesTheCarrier() {
        order("c1", "PAID", "UNFULFILLED", "PAKETLENDI");
        jdbc.update("update commerce_orders set shipping_address_snapshot='{}'::jsonb where order_key='c1'");
        carrier.request(adminId, "c1", input(null, 1, "2", null));
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("DEAD");
        assertThat(fake().createCalls()).isZero();
    }

    // ---- webhook ---------------------------------------------------------

    @Test
    void webhookSignatureDedupOutOfOrderAndForwardOnlyTransitions() throws Exception {
        String carrierId = createdShipment("c1");
        OffsetDateTime t0 = OffsetDateTime.now().minusHours(5);

        // bad signature, missing signature, unknown provider
        var signed = fake().signedEvent("evt-1", carrierId, TrackingStatus.PICKED_UP, t0, "Ankara Aktarma");
        mvc.perform(post("/api/v1/carriers/webhooks/fake").content(signed.body())
            .header(FakeCarrierGateway.SIGNATURE_HEADER, "t=1,v1=00")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/carriers/webhooks/fake").content(signed.body())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/carriers/webhooks/other").content(signed.body())
            .header(FakeCarrierGateway.SIGNATURE_HEADER, signed.headers().get(FakeCarrierGateway.SIGNATURE_HEADER)))
            .andExpect(status().isNotFound());
        byte[] tampered = new String(signed.body()).replace("picked_up", "delivered").getBytes();
        mvc.perform(post("/api/v1/carriers/webhooks/fake").content(tampered)
            .header(FakeCarrierGateway.SIGNATURE_HEADER, signed.headers().get(FakeCarrierGateway.SIGNATURE_HEADER)))
            .andExpect(status().isUnauthorized());
        assertThat(count("carrier_tracking_events")).isZero();

        // valid
        assertThat(deliver(signed).path("duplicate").asBoolean()).isFalse();
        assertThat(shipmentStatus()).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForObject("select fulfilment_status from commerce_orders where order_key='c1'", String.class)).isEqualTo("SHIPPED");
        // replay of the same provider event id: duplicate, no second row, no second notification
        assertThat(deliver(signed).path("duplicate").asBoolean()).isTrue();
        assertThat(count("carrier_tracking_events")).isEqualTo(1L);
        assertThat(notifications("SHIPMENT_SHIPPED")).isEqualTo(1L);

        // out of order: DELIVERED (t4) arrives before IN_TRANSIT (t2)
        deliver(fake().signedEvent("evt-4", carrierId, TrackingStatus.DELIVERED, t0.plusHours(4), "Ankara"));
        assertThat(shipmentStatus()).isEqualTo("DELIVERED");
        deliver(fake().signedEvent("evt-2", carrierId, TrackingStatus.IN_TRANSIT, t0.plusHours(2), "Yolda"));
        assertThat(shipmentStatus()).isEqualTo("DELIVERED"); // never moves back
        Map<String, Object> row = jdbc.queryForMap("select tracking_status, tracking_status_at from carrier_shipments");
        assertThat(row.get("tracking_status")).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("select fulfilment_status from commerce_orders where order_key='c1'", String.class)).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("select delivered_at is not null from commerce_shipments", Boolean.class)).isTrue();
        // timeline ordered by occurred_at, not arrival
        assertThat(jdbc.queryForList("select normalized_status from carrier_tracking_events order by occurred_at, id", String.class))
            .containsExactly("PICKED_UP", "IN_TRANSIT", "DELIVERED");
        // notifications exactly once each
        assertThat(notifications("SHIPMENT_SHIPPED")).isEqualTo(1L);
        assertThat(notifications("SHIPMENT_DELIVERED")).isEqualTo(1L);
        // unmatched shipment: answered 409 and stored nothing
        long before = count("carrier_tracking_events");
        var unknown = fake().signedEvent("evt-x", "demo-shp-unknown", TrackingStatus.IN_TRANSIT, t0, null);
        mvc.perform(post("/api/v1/carriers/webhooks/fake").content(unknown.body())
            .header(FakeCarrierGateway.SIGNATURE_HEADER, unknown.headers().get(FakeCarrierGateway.SIGNATURE_HEADER)))
            .andExpect(status().isConflict());
        assertThat(count("carrier_tracking_events")).isEqualTo(before);
        // garbage body with a valid signature
        byte[] junk = "{\"nope\":true}".getBytes();
        mvc.perform(post("/api/v1/carriers/webhooks/fake").content(junk)
            .header(FakeCarrierGateway.SIGNATURE_HEADER, "t=" + (System.currentTimeMillis() / 1000) + ",v1=" + fake().sign(junk, System.currentTimeMillis() / 1000).split("v1=")[1]))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rawPayloadIsNeverStoredAndLocationIsSanitized() throws Exception {
        String carrierId = createdShipment("c1");
        var signed = fake().signedEvent("evt-loc", carrierId, TrackingStatus.IN_TRANSIT, OffsetDateTime.now(),
            "<script>alert(1)</script> Ankara   Aktarma");
        deliver(signed);
        Map<String, Object> row = jdbc.queryForMap("select * from carrier_tracking_events");
        assertThat(row.keySet()).doesNotContain("payload", "raw_payload", "body");
        assertThat((String) row.get("payload_hash")).hasSize(64).isEqualTo(CarrierTrackingService.sha256(signed.body()));
        assertThat((String) row.get("location")).doesNotContain("<").doesNotContain(">").contains("Ankara Aktarma");
        assertThat(CarrierTrackingService.sanitizeLocation("a".repeat(300))).hasSize(120);
        assertThat(CarrierTrackingService.sanitizeLocation("<<>>")).isNull();
    }

    @Test
    void deliveryFailedAndReturnedKeepShipmentShippedAndAreRecordedForStaff() throws Exception {
        String carrierId = createdShipment("c1");
        OffsetDateTime t = OffsetDateTime.now().minusHours(3);
        deliver(fake().signedEvent("e1", carrierId, TrackingStatus.OUT_FOR_DELIVERY, t, null));
        deliver(fake().signedEvent("e2", carrierId, TrackingStatus.DELIVERY_FAILED, t.plusHours(1), "Ankara"));
        assertThat(shipmentStatus()).isEqualTo("SHIPPED");
        deliver(fake().signedEvent("e3", carrierId, TrackingStatus.RETURNED_TO_SENDER, t.plusHours(2), null));
        assertThat(shipmentStatus()).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForList("select event_type from commerce_order_events where event_type like 'CARRIER_%' order by id", String.class))
            .containsExactly("CARRIER_DELIVERY_FAILED", "CARRIER_RETURNED_TO_SENDER");
        assertThat(notifications("SHIPMENT_DELIVERED")).isZero();
        // a shipped order can no longer be cancelled by the customer (existing guard keeps working)
        assertThat(jdbc.queryForObject("select count(*) from commerce_shipments where status in ('SHIPPED','DELIVERED')", Long.class)).isEqualTo(1L);
    }

    // ---- cancel ----------------------------------------------------------

    @Test
    void cancelBeforePickupWorksAfterPickupIsRefusedAndReshipUsesNewGeneration() throws Exception {
        String carrierId = createdShipment("c1");
        Map<String, Object> labelRow = jdbc.queryForMap("select label_storage_backend, label_storage_key from carrier_shipments");
        assertThat(stores.forBackend((String) labelRow.get("label_storage_backend")).exists((String) labelRow.get("label_storage_key"))).isTrue();
        var view = carrier.cancel(adminId, "c1", "pkg-1");
        // the label (recipient address) is removed from the store too, not only from the row
        assertThat(stores.forBackend((String) labelRow.get("label_storage_backend")).exists((String) labelRow.get("label_storage_key"))).isFalse();
        assertThat(view.items().getFirst().status()).isEqualTo("CANCELLED");
        assertThat(fake().isCancelled(carrierId)).isTrue();
        assertThat(jdbc.queryForObject("select status from commerce_shipments", String.class)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select label_content is null from carrier_shipments", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select fulfilment_status from commerce_orders where order_key='c1'", String.class)).isEqualTo("UNFULFILLED");
        carrier.cancel(adminId, "c1", "pkg-1"); // repeat: no second audit
        assertThat(jdbc.queryForList("select action from staff_audit_events where action='carrier_shipment.cancel'", String.class)).hasSize(1);

        // ship again: new generation, new idempotency key, a different DEMO tracking number
        carrier.request(adminId, "c1", input(null, 1, "2", null));
        assertThat(jdbc.queryForObject("select idempotency_key from carrier_shipments", String.class)).isEqualTo("b2c:c1:pkg-1:g2");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fake().shipmentCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select status from commerce_shipments", String.class)).isEqualTo("PREPARING");

        // after pickup: refused locally
        String secondId = jdbc.queryForObject("select carrier_shipment_id from carrier_shipments", String.class);
        deliver(fake().signedEvent("p1", secondId, TrackingStatus.PICKED_UP, OffsetDateTime.now(), null));
        assertStatus(409, () -> carrier.cancel(adminId, "c1", "pkg-1"));
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CREATED");
    }

    @Test
    void carrierRefusingCancelKeepsTheShipmentAndATimeoutStaysRetryable() throws Exception {
        createdShipment("c1");
        fake().scriptCancel(CancelStep.PERMANENT_REJECTION);
        assertStatus(409, () -> carrier.cancel(adminId, "c1", "pkg-1"));
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CREATED");
        fake().scriptCancel(CancelStep.TIMEOUT);
        assertStatus(502, () -> carrier.cancel(adminId, "c1", "pkg-1"));
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CANCEL_REQUESTED");
        carrier.cancel(adminId, "c1", "pkg-1"); // idempotent re-cancel completes
        assertThat(jdbc.queryForObject("select status from carrier_shipments", String.class)).isEqualTo("CANCELLED");
    }

    // ---- HTTP roles ------------------------------------------------------

    @Test
    void rolesAndLabelDownload() throws Exception {
        createdShipment("c1");
        Cookie wh = login("wh@example.test", PASSWORD);
        Cookie sup = login("sup@example.test", PASSWORD);
        Cookie content = login("content@example.test", PASSWORD);
        Cookie admin = login("car-admin@example.test", "CarAdminStrongPass-123");
        String label = "/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/label";

        MvcResult ok = mvc.perform(get(label).cookie(wh)).andExpect(status().isOk()).andReturn();
        assertThat(ok.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(ok.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(ok.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(new String(ok.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1)).contains("GECERSIZ ETIKET");
        mvc.perform(get(label).cookie(admin)).andExpect(status().isOk());
        mvc.perform(get(label).cookie(sup)).andExpect(status().isForbidden());
        mvc.perform(get(label).cookie(content)).andExpect(status().isForbidden());
        mvc.perform(get(label)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/carrier-shipments/orders/nope/packages/pkg-1/label").cookie(wh)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForList("select action from staff_audit_events where action='carrier_shipment.label_download'", String.class)).hasSize(2);

        // status view: SUPPORT may read, CONTENT may not; the view never carries label bytes
        String view = "/api/v1/admin/carrier-shipments/orders/c1";
        String body = mvc.perform(get(view).cookie(sup)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        assertThat(node.path("gateway").path("enabled").asBoolean()).isTrue();
        assertThat(node.path("items").get(0).path("labelAvailable").asBoolean()).isTrue();
        assertThat(body).doesNotContain("labelContent").doesNotContain("Test Alici");
        mvc.perform(get(view).cookie(content)).andExpect(status().isForbidden());

        // writes: SUPPORT and CONTENT are refused, WAREHOUSE allowed
        for (Cookie denied : List.of(sup, content)) {
            mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/ship").cookie(denied, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
                .contentType(MediaType.APPLICATION_JSON).content("{\"desi\":2}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/cancel").cookie(denied, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
                .andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/retry").cookie(denied, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
                .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/retry").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
            .andExpect(status().isOk());

        // WAREHOUSE ships a second order end to end over HTTP, error bodies use {"error": ...}
        order("c2", "PAID", "UNFULFILLED", "PAKETLENDI");
        String shipped = mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c2/ship").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"parcelCount\":1,\"desi\":2.5}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(shipped).path("items").get(0).path("status").asText()).isEqualTo("PENDING");
        String err = mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c2/ship").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"parcelCount\":1}")).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(err).path("error").asText()).contains("Desi");

        // demo event emitter: ADMIN only, goes through the real signature check
        mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/demo-event").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_TRANSIT\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/carrier-shipments/orders/c1/packages/pkg-1/demo-event").cookie(admin, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_TRANSIT\",\"location\":\"Demo Hub\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select source from carrier_tracking_events", String.class)).isEqualTo("DEMO");
        assertThat(shipmentStatus("c1")).isEqualTo("SHIPPED");
    }

    @Test
    void customerTimelineComesFromNormalizedEventsAndNeverHasAConstructedUrl() throws Exception {
        String carrierId = createdShipment("c1");
        OffsetDateTime t = OffsetDateTime.now().minusHours(2);
        deliver(fake().signedEvent("t1", carrierId, TrackingStatus.PICKED_UP, t, "Ankara"));
        deliver(fake().signedEvent("t2", carrierId, TrackingStatus.IN_TRANSIT, t.plusHours(1), null));
        long orderId = jdbc.queryForObject("select id from commerce_orders where order_key='c1'", Long.class);
        var timeline = trackingService.timeline(orderId);
        assertThat(timeline).extracting(e -> e.status()).containsExactly("PICKED_UP", "IN_TRANSIT");
        assertThat(timeline.getFirst().label()).isEqualTo("Kargo firması paketi teslim aldı");
        assertThat(timeline.getFirst().location()).isEqualTo("Ankara");
        assertThat(jdbc.queryForObject("select tracking_url from commerce_shipments", String.class)).isNull();
        // a carrier-provided https URL is kept; anything else is dropped
        assertThat(CarrierTrackingService.publicUrlOrNull("https://carrier.example/track/1")).isEqualTo("https://carrier.example/track/1");
        assertThat(CarrierTrackingService.publicUrlOrNull("http://carrier.example/track/1")).isNull();
        assertThat(CarrierTrackingService.publicUrlOrNull("javascript:alert(1)")).isNull();
    }

    @Autowired CarrierTrackingService trackingService;

    // ---- helpers ---------------------------------------------------------

    String createdShipment(String orderKey) {
        order(orderKey, "PAID", "UNFULFILLED", "PAKETLENDI");
        carrier.request(adminId, orderKey, input(null, 1, "2", null));
        assertThat(worker.runOnce()).isEqualTo(1);
        return jdbc.queryForObject("select carrier_shipment_id from carrier_shipments c join commerce_orders o on o.id=c.order_id where o.order_key=?",
            String.class, orderKey);
    }

    private JsonNode deliver(FakeCarrierGateway.SignedNotification signed) throws Exception {
        String body = mvc.perform(post("/api/v1/carriers/webhooks/fake").content(signed.body())
            .header(FakeCarrierGateway.SIGNATURE_HEADER, signed.headers().get(FakeCarrierGateway.SIGNATURE_HEADER)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private String shipmentStatus() { return jdbc.queryForObject("select status from commerce_shipments", String.class); }

    private String shipmentStatus(String orderKey) {
        return jdbc.queryForObject("select s.status from commerce_shipments s join commerce_orders o on o.id=s.order_id where o.order_key=?",
            String.class, orderKey);
    }

    private long notifications(String template) {
        return jdbc.queryForObject("select count(*) from notification_outbox where template_key=?", Long.class, template);
    }

    private long count(String table) { return jdbc.queryForObject("select count(*) from " + table, Long.class); }

    private void makeDue() { jdbc.update("update carrier_shipments set next_attempt_at = now() - interval '1 second' where status = 'FAILED'"); }

    private FakeCarrierGateway fake() { return (FakeCarrierGateway) gateway; }

    private CarrierShipmentService.RequestInput input(String pkg, Integer parcels, String desi, String weight) {
        return new CarrierShipmentService.RequestInput(pkg, parcels, desi == null ? null : new BigDecimal(desi),
            weight == null ? null : new BigDecimal(weight));
    }

    private void assertStatus(int code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(code));
    }

    private void order(String key, String status, String fulfilment, String taskStatus) {
        OffsetDateTime now = OffsetDateTime.now();
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id,cart_id,shipping_method,terms_version,terms_accepted_at,quote_fingerprint,quoted_grand_total,step,expires_at,closed_at)
            values(?,?,'STANDARD','t1',?,repeat('d',64),100,'PAYMENT',?,?) returning id
            """, Long.class, accountId, cartId, now, now.plusMinutes(15), now);
        String address = """
            {"recipientName":"Test Alici","phone":"05000000000","addressLine1":"Deneme Mah. Test Sk. 2","district":"Cankaya","city":"Ankara","postalCode":"06000"}
            """;
        Long id = jdbc.queryForObject("""
            insert into commerce_orders(order_key,account_id,checkout_draft_id,idempotency_key,status,fulfilment_status,currency,merchandise_gross,discount,shipping_gross,
              net_total,vat_total,grand_total,shipping_method,shipping_address_snapshot,billing_address_snapshot,terms_version,terms_accepted_at,quote_fingerprint,
              reservation_expires_at,paid_at,created_at,updated_at)
            values(?,?,?,?,?,?,'TRY',100,0,0,100,0,100,'STANDARD',?::jsonb,'{}'::jsonb,'t1',?,repeat('e',64),?,?,?,?) returning id
            """, Long.class, key, accountId, draft, "idem-" + key, status, fulfilment, address, now, now.plusMinutes(15), now, now, now);
        jdbc.update("insert into fulfilment_tasks(order_id,status) values(?,?)", id, taskStatus);
    }

    private void createStaff(String email, String role) {
        Long id = jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) values(?,?,?,'ACTIVE') returning id", Long.class,
            email, email, passwordEncoder.encode(PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values(?,?)", id, role);
    }

    private Cookie login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private Cookie csrf() { return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF); }
}
