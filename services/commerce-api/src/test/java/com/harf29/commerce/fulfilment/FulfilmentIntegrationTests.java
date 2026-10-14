package com.harf29.commerce.fulfilment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.returns.ReturnService;
import com.harf29.commerce.staff.StaffPrincipal;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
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
class FulfilmentIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "ful-admin@example.test");
        registry.add("staff.bootstrap-password", () -> "FulAdminStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_ful");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired FulfilmentService fulfilment;
    @Autowired PickListService pickLists;
    @Autowired BulkOperationsService bulk;
    @Autowired ReturnService returnService;

    long skuA, skuB, accountId, cartId;
    StaffPrincipal alice, bob, admin;

    @BeforeEach
    void seed() {
        for (String t : List.of("staff_audit_events", "staff_sessions", "fulfilment_scans", "fulfilment_pick_lists", "fulfilment_tasks",
            "return_request_events", "return_request_lines", "return_requests", "order_internal_notes", "order_operations")) jdbc.update("delete from " + t);
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> 'ful-admin@example.test')");
        jdbc.update("delete from staff_accounts where normalized_email <> 'ful-admin@example.test'");
        for (String t : List.of("payment_reconciliation_jobs", "payment_attempts", "inventory_reservations", "commerce_order_events", "commerce_shipments", "commerce_order_lines",
            "commerce_orders", "checkout_drafts", "commerce_cart_items", "commerce_carts", "notification_outbox", "customer_access_events", "customer_favorites", "customer_addresses",
            "customer_account_tokens", "customer_sessions", "customer_auth_rate_limits", "customer_accounts", "search_index_outbox", "catalog_product_images", "catalog_sku_option_values",
            "catalog_product_attribute_values", "catalog_attribute_options", "catalog_attributes", "catalog_skus", "catalog_product_categories", "catalog_products", "catalog_categories", "catalog_brands"))
            jdbc.update("delete from " + t);
        accountId = jdbc.queryForObject("insert into customer_accounts(email,normalized_email,password_hash,email_verified_at,status) values('ful-buyer@example.test','ful-buyer@example.test','x',now(),'ACTIVE') returning id", Long.class);
        cartId = jdbc.queryForObject("insert into commerce_carts(customer_account_id,status) values(?,'OPEN') returning id", Long.class, accountId);
        Long brand = jdbc.queryForObject("insert into catalog_brands(slug,name,erp_external_id) values('ful-brand','Ful Brand','ERP-FUL-B') returning id", Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id,slug,brand_id,name,description,is_active,publication_status,published_at,source_revision)
            values('ERP-FUL-P','ful-product',?, 'Ful Product','x',true,'PUBLISHED',now()-interval '1 day',1) returning id
            """, Long.class, brand);
        skuA = sku(product, "FUL-A", "8690000000011", "a");
        skuB = sku(product, "FUL-B", "8690000000022", "b");
        createStaff("alice@example.test", "WAREHOUSE");
        createStaff("bob@example.test", "WAREHOUSE");
        alice = principal("alice@example.test");
        bob = principal("bob@example.test");
        admin = principal("ful-admin@example.test");
    }

    // ---------- state machine ----------
    @Test
    void stateMachineHappyPathAndInvalidTransitions() {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"), line(skuB, "FUL-B", "1"));
        assertThat(fulfilment.get("o1").task().status()).isEqualTo("BEKLIYOR");
        // invalid before claim
        assertConflict(() -> fulfilment.completePick("o1", alice.staffId(), 0));
        assertConflict(() -> fulfilment.pack("o1", alice.staffId(), 0));
        assertConflict(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "1")));
        var claimed = fulfilment.claim("o1", alice, 0);
        assertThat(claimed.task().status()).isEqualTo("TOPLANIYOR");
        assertThat(claimed.task().version()).isEqualTo(1);
        // idempotent re-claim by same staff
        assertThat(fulfilment.claim("o1", alice, 0).task().version()).isEqualTo(1);
        assertConflict(() -> fulfilment.claim("o1", bob, 1));
        // incomplete pick rejected
        assertConflict(() -> fulfilment.completePick("o1", alice.staffId(), 1));
        fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "2"));
        fulfilment.scan("o1", alice.staffId(), scan("8690000000022", "1"));
        // wrong staff / stale version
        assertConflict(() -> fulfilment.completePick("o1", bob.staffId(), 1));
        assertConflict(() -> fulfilment.completePick("o1", alice.staffId(), 0));
        assertConflict(() -> fulfilment.pack("o1", alice.staffId(), 1));
        assertThat(fulfilment.completePick("o1", alice.staffId(), 1).task().status()).isEqualTo("TOPLANDI");
        // scanning after completion is rejected
        assertConflict(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "1")));
        var packed = fulfilment.pack("o1", alice.staffId(), 2);
        assertThat(packed.task().status()).isEqualTo("PAKETLENDI");
        assertThat(packed.shipmentHref()).isEqualTo("/siparisler/o1");
        assertConflict(() -> fulfilment.release("o1", alice, 3));
        assertThat(jdbc.queryForList("select action from staff_audit_events where target_key='o1' order by id", String.class))
            .containsExactly("FULFILMENT_CLAIMED", "FULFILMENT_PICK_COMPLETED", "FULFILMENT_PACKED");
        // stock is untouched
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where id=?", BigDecimal.class, skuA)).isEqualByComparingTo("50");
    }

    @Test
    void releaseReturnsTaskToQueueAndKeepsScans() {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"));
        fulfilment.claim("o1", alice, 0);
        fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "1"));
        assertConflict(() -> fulfilment.release("o1", bob, 1)); // not owner, not supervisor
        var released = fulfilment.release("o1", alice, 1);
        assertThat(released.task().status()).isEqualTo("BEKLIYOR");
        assertThat(released.task().assigneeStaffId()).isNull();
        assertThat(released.lines().getFirst().picked()).isEqualByComparingTo("1");
        var again = fulfilment.claim("o1", bob, 2);
        assertThat(again.task().assigneeStaffId()).isEqualTo(bob.staffId());
        // supervisor can release someone else's task
        assertThat(fulfilment.release("o1", admin, 3).task().status()).isEqualTo("BEKLIYOR");
    }

    // ---------- scans ----------
    @Test
    void scanValidationWrongItemOverPickBarcodeAndIdempotency() {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"));
        fulfilment.claim("o1", alice, 0);
        assertThatThrownBy(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-B", "1")))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(422));
        assertThatThrownBy(() -> fulfilment.scan("o1", alice.staffId(), scan("UNKNOWN", "1"))).isInstanceOf(ResponseStatusException.class);
        // barcode match, lower-case SKU match
        fulfilment.scan("o1", alice.staffId(), scan("8690000000011", "1"));
        String repeatKey = UUID.randomUUID().toString();
        var first = fulfilment.scan("o1", alice.staffId(), new FulfilmentService.ScanInput(repeatKey, "ful-a", BigDecimal.ONE));
        assertThat(first.replay()).isFalse();
        assertThat(first.line().picked()).isEqualByComparingTo("2");
        // repeat with same request id does not double count
        var replay = fulfilment.scan("o1", alice.staffId(), new FulfilmentService.ScanInput(repeatKey, "ful-a", BigDecimal.ONE));
        assertThat(replay.replay()).isTrue();
        assertThat(replay.line().picked()).isEqualByComparingTo("2");
        // same id with different payload conflicts
        assertConflict(() -> fulfilment.scan("o1", alice.staffId(), new FulfilmentService.ScanInput(repeatKey, "ful-a", new BigDecimal("2"))));
        // over-pick
        assertThatThrownBy(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "1")))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                assertThat(e.getStatusCode().value()).isEqualTo(409);
                assertThat(e.getReason()).contains("Fazla toplama");
            });
        assertThat(jdbc.queryForObject("select count(*) from fulfilment_scans", Integer.class)).isEqualTo(2);
        // void restores remaining quantity
        long scanId = jdbc.queryForObject("select max(id) from fulfilment_scans", Long.class);
        assertThat(fulfilment.voidScan("o1", alice.staffId(), scanId).lines().getFirst().picked()).isEqualByComparingTo("1");
        // invalid quantities
        assertThatThrownBy(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "0"))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> fulfilment.scan("o1", alice.staffId(), scan("FUL-A", "0.0001"))).isInstanceOf(ResponseStatusException.class);
        // another staff cannot scan
        assertConflict(() -> fulfilment.scan("o1", bob.staffId(), scan("FUL-A", "1")));
    }

    // ---------- concurrency ----------
    @Test
    void concurrentClaimByTwoStaffHasExactlyOneWinner() throws Exception {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "1"));
        var start = new CountDownLatch(1);
        var wins = new java.util.concurrent.atomic.AtomicInteger();
        var losses = new java.util.concurrent.atomic.AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> futures = new ArrayList<>();
            for (var who : List.of(alice, bob)) futures.add(pool.submit(() -> {
                try {
                    start.await();
                    fulfilment.claim("o1", who, 0);
                    wins.incrementAndGet();
                } catch (ResponseStatusException e) {
                    if (e.getStatusCode().value() != 409) throw e;
                    losses.incrementAndGet();
                } catch (InterruptedException e) { throw new RuntimeException(e); }
            }));
            start.countDown();
            for (var f : futures) f.get();
        }
        assertThat(wins.get()).isEqualTo(1);
        assertThat(losses.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='FULFILMENT_CLAIMED'", Integer.class)).isEqualTo(1);
    }

    // ---------- pick list / queue ----------
    @Test
    void pickListAggregatesAndCancelledOrdersDropOut() {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"), line(skuB, "FUL-B", "1"));
        order("o2", "PAID", "PREPARING", line(skuA, "FUL-A", "3"));
        order("o3", "CANCELLED", "CANCELLED", line(skuA, "FUL-A", "5"));
        order("o4", "AWAITING_PAYMENT", "UNFULFILLED", line(skuA, "FUL-A", "7"));
        var created = pickLists.create(alice.staffId(), new PickListService.CreateInput(List.of("o1", "o2", "o3", "o4", "missing")));
        assertThat(created.orderCount()).isEqualTo(2);
        assertThat(created.skipped()).extracting(PickListService.Skipped::orderKey).containsExactlyInAnyOrder("o3", "o4", "missing");
        var view = pickLists.get(created.listKey());
        assertThat(view.lines()).hasSize(2);
        var a = view.lines().stream().filter(l -> l.skuCode().equals("FUL-A")).findFirst().orElseThrow();
        assertThat(a.totalQuantity()).isEqualByComparingTo("5");
        assertThat(a.orders()).hasSize(2);
        assertThat(view.lines().stream().filter(l -> l.skuCode().equals("FUL-B")).findFirst().orElseThrow().totalQuantity()).isEqualByComparingTo("1");
        // order cancelled after list creation drops out of the view
        jdbc.update("update commerce_orders set status='CANCELLED', fulfilment_status='CANCELLED' where order_key='o2'");
        var after = pickLists.get(created.listKey());
        assertThat(after.dropped()).extracting(PickListService.Skipped::orderKey).containsExactly("o2");
        assertThat(after.lines().stream().filter(l -> l.skuCode().equals("FUL-A")).findFirst().orElseThrow().totalQuantity()).isEqualByComparingTo("2");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='PICK_LIST_CREATED'", Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> pickLists.create(alice.staffId(), new PickListService.CreateInput(List.of("o3")))).isInstanceOf(ResponseStatusException.class);
        // queue excludes cancelled / unpaid / shipped
        jdbc.update("update commerce_orders set fulfilment_status='SHIPPED' where order_key='o1'");
        assertThat(fulfilment.queue("", "", "", 0, alice.staffId()).items()).isEmpty();
    }

    @Test
    void queueFiltersByStatusAssigneeAndKey() {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "1"));
        order("o2", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "1"));
        fulfilment.claim("o2", alice, 0);
        assertThat(fulfilment.queue("", "", "", 0, alice.staffId()).total()).isEqualTo(2);
        assertThat(fulfilment.queue("BEKLIYOR", "", "", 0, alice.staffId()).items()).extracting(FulfilmentService.QueueRow::orderKey).containsExactly("o1");
        assertThat(fulfilment.queue("", "ME", "", 0, alice.staffId()).items()).extracting(FulfilmentService.QueueRow::orderKey).containsExactly("o2");
        assertThat(fulfilment.queue("", "ME", "", 0, bob.staffId()).items()).isEmpty();
        assertThat(fulfilment.queue("", "UNASSIGNED", "", 0, bob.staffId()).items()).extracting(FulfilmentService.QueueRow::orderKey).containsExactly("o1");
        assertThat(fulfilment.queue("", "", "o2", 0, bob.staffId()).total()).isEqualTo(1);
        assertThatThrownBy(() -> fulfilment.queue("NOPE", "", "", 0, 1)).isInstanceOf(ResponseStatusException.class);
    }

    // ---------- roles / CSRF over HTTP ----------
    @Test
    void roleAndCsrfRules() throws Exception {
        order("o1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "1"));
        createStaff("support@example.test", "SUPPORT");
        createStaff("content@example.test", "CONTENT");
        Cookie support = login("support@example.test"), content = login("content@example.test"), wh = login("alice@example.test"), adminCookie = login("ful-admin@example.test");
        mvc.perform(get("/api/v1/admin/fulfilment/queue")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/fulfilment/queue").cookie(content)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/fulfilment/orders/o1").cookie(content)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/fulfilment/queue").cookie(support)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/fulfilment/orders/o1").cookie(support)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/fulfilment/pick-lists").cookie(support)).andExpect(status().isOk());
        String body = "{\"version\":0}";
        // SUPPORT is read-only (CSRF valid but forbidden)
        mvc.perform(post("/api/v1/admin/fulfilment/orders/o1/claim").cookie(support, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/fulfilment/pick-lists").cookie(support, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content("{\"orderKeys\":[\"o1\"]}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/fulfilment/orders/o1/claim").cookie(content, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        // CSRF required
        mvc.perform(post("/api/v1/admin/fulfilment/orders/o1/claim").cookie(wh).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from fulfilment_tasks", Integer.class)).isZero();
        MvcResult claimed = mvc.perform(post("/api/v1/admin/fulfilment/orders/o1/claim").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(claimed.getResponse().getContentAsString()).path("task").path("status").asText()).isEqualTo("TOPLANIYOR");
        // scan over HTTP: wrong item -> 422 with a clear error
        String scanBody = "{\"requestKey\":\"" + UUID.randomUUID() + "\",\"code\":\"NOPE\",\"quantity\":1}";
        MvcResult wrong = mvc.perform(post("/api/v1/admin/fulfilment/orders/o1/scan").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content(scanBody)).andExpect(status().isUnprocessableEntity()).andReturn();
        assertThat(json.readTree(wrong.getResponse().getContentAsString()).path("error").asText()).contains("Yanlış ürün");
        // bulk + assignable staff are not for WAREHOUSE; admin allowed
        mvc.perform(get("/api/v1/admin/assignable-staff").cookie(wh)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/assignable-staff").cookie(content)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/orders/bulk/assignment").cookie(wh, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content("{\"staffId\":null,\"items\":[]}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/order-search/export").cookie(wh)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/order-search/export").cookie(content)).andExpect(status().isForbidden());
        MvcResult csv = mvc.perform(get("/api/v1/admin/order-search/export").cookie(adminCookie)).andExpect(status().isOk()).andReturn();
        String text = csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(text).contains("o1").doesNotContain("ful-buyer@example.test");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='ORDERS_EXPORTED'", Integer.class)).isEqualTo(1);
    }

    // ---------- bulk ----------
    @Test
    void bulkAssignmentPartialFailureAuditAndCap() throws Exception {
        for (int i = 1; i <= 3; i++) order("b" + i, "PAID", "UNFULFILLED", line(skuA, "FUL-A", "1"));
        // b2 already assigned by someone else; b3 gets a stale version
        jdbc.update("insert into order_operations(order_id,assigned_staff_id,version) select id,?,4 from commerce_orders where order_key='b2'", bob.staffId());
        jdbc.update("insert into order_operations(order_id,version) select id,2 from commerce_orders where order_key='b3'");
        createStaff("sup@example.test", "SUPPORT");
        var sup = principal("sup@example.test");
        var items = List.of(new BulkOperationsService.Item("b1", 0), new BulkOperationsService.Item("b2", 4), new BulkOperationsService.Item("b3", 0), new BulkOperationsService.Item("nope", 0));
        var res = bulk.assign(sup, new BulkOperationsService.AssignInput(alice.staffId(), items));
        assertThat(res.succeeded()).isEqualTo(1);
        assertThat(res.failed()).isEqualTo(3);
        assertThat(res.results().get(0).ok()).isTrue();
        assertThat(res.results().subList(1, 4)).allMatch(r -> !r.ok() && r.reason() != null);
        assertThat(jdbc.queryForObject("select assigned_staff_id from order_operations o join commerce_orders c on c.id=o.order_id where c.order_key='b1'", Long.class)).isEqualTo(alice.staffId());
        assertThat(jdbc.queryForObject("select assigned_staff_id from order_operations o join commerce_orders c on c.id=o.order_id where c.order_key='b2'", Long.class)).isEqualTo(bob.staffId());
        assertThat(jdbc.queryForList("select target_key from staff_audit_events where action='ORDER_ASSIGNED_BULK'", String.class)).containsExactly("b1");
        // supervisor may reassign
        var res2 = bulk.assign(admin, new BulkOperationsService.AssignInput(alice.staffId(), List.of(new BulkOperationsService.Item("b2", 4))));
        assertThat(res2.succeeded()).isEqualTo(1);
        // cap, duplicates, empty, unknown assignee
        var many = new ArrayList<BulkOperationsService.Item>();
        for (int i = 0; i < 101; i++) many.add(new BulkOperationsService.Item("k" + i, 0));
        assertThatThrownBy(() -> bulk.assign(admin, new BulkOperationsService.AssignInput(alice.staffId(), many))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bulk.assign(admin, new BulkOperationsService.AssignInput(alice.staffId(), List.of(new BulkOperationsService.Item("b1", 1), new BulkOperationsService.Item("b1", 1))))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bulk.assign(admin, new BulkOperationsService.AssignInput(alice.staffId(), List.of()))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> bulk.assign(admin, new BulkOperationsService.AssignInput(999999L, List.of(new BulkOperationsService.Item("b1", 1))))).isInstanceOf(ResponseStatusException.class);
        // HTTP: cap enforced
        Cookie adminCookie = login("ful-admin@example.test");
        var big = json.writeValueAsString(new BulkOperationsService.AssignInput(alice.staffId(), many));
        mvc.perform(post("/api/v1/admin/orders/bulk/assignment").cookie(adminCookie, csrf()).header(AccountCsrfFilter.HEADER_NAME, token()).contentType(MediaType.APPLICATION_JSON).content(big)).andExpect(status().isBadRequest());
    }

    @Test
    void bulkReceiveReturnsProcessesEachItemAndAudits() {
        order("r1", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"));
        order("r2", "PAID", "UNFULFILLED", line(skuA, "FUL-A", "2"));
        String k1 = returnFor("r1"), k2 = returnFor("r2");
        returnService.transition(k1, new ReturnService.Transition(0, "APPROVED", ""), admin.staffId());
        // k2 stays SUBMITTED -> cannot be received
        var res = bulk.receiveReturns(admin, List.of(new BulkOperationsService.Item(k1, 1), new BulkOperationsService.Item(k2, 0), new BulkOperationsService.Item("ret_missing", 0)));
        assertThat(res.succeeded()).isEqualTo(1);
        assertThat(res.failed()).isEqualTo(2);
        assertThat(returnService.get(k1).status()).isEqualTo("RECEIVED");
        assertThat(returnService.get(k2).status()).isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForList("select target_key from staff_audit_events where action='RETURN_RECEIVED'", String.class)).containsExactly(k1);
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where id=?", BigDecimal.class, skuA)).isEqualByComparingTo("50");
        // stale version on an already-received item fails
        var again = bulk.receiveReturns(admin, List.of(new BulkOperationsService.Item(k1, 1)));
        assertThat(again.failed()).isEqualTo(1);
        var big = new ArrayList<BulkOperationsService.Item>();
        for (int i = 0; i < 101; i++) big.add(new BulkOperationsService.Item("ret_" + i, 0));
        assertThatThrownBy(() -> bulk.receiveReturns(admin, big)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void csvCellsGuardAgainstFormulaInjection() {
        String line = BulkOperationsService.csv(new String[]{"=cmd", "a;b", "plain", "@x"});
        assertThat(line).isEqualTo("'=cmd;\"a;b\";plain;'@x\r\n");
    }

    // ---------- helpers ----------
    private String returnFor(String orderKey) {
        long buyer = accountId;
        return returnService.create(buyer, orderKey, new ReturnService.CreateInput(UUID.randomUUID().toString(), "DAMAGED", "test",
            List.of(new ReturnService.LineInput(1, BigDecimal.ONE)))).returnKey();
    }

    private void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
    }

    private FulfilmentService.ScanInput scan(String code, String qty) {
        return new FulfilmentService.ScanInput(UUID.randomUUID().toString(), code, new BigDecimal(qty));
    }

    private record Line(long skuId, String code, String qty) {}
    private Line line(long skuId, String code, String qty) { return new Line(skuId, code, qty); }

    private long sku(long product, String code, String barcode, String variant) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,public_price,stock_quantity,is_active,source_revision)
            values(?,?,?,?,?,'AD','TRY',20,100,50,true,1) returning id
            """, Long.class, product, "ERP-" + code, code, variant, barcode);
    }

    private void order(String key, String status, String fulfilment, Line... lines) {
        OffsetDateTime now = OffsetDateTime.now();
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id,cart_id,shipping_method,terms_version,terms_accepted_at,quote_fingerprint,quoted_grand_total,step,expires_at,closed_at)
            values(?,?,'STANDARD','t1',?,repeat('d',64),100,'PAYMENT',?,?) returning id
            """, Long.class, accountId, cartId, now, now.plusMinutes(15), now);
        Long id = jdbc.queryForObject("""
            insert into commerce_orders(order_key,account_id,checkout_draft_id,idempotency_key,status,fulfilment_status,currency,merchandise_gross,discount,shipping_gross,
              net_total,vat_total,grand_total,shipping_method,shipping_address_snapshot,billing_address_snapshot,terms_version,terms_accepted_at,quote_fingerprint,
              reservation_expires_at,paid_at,created_at,updated_at)
            values(?,?,?,?,?,?,'TRY',100,0,0,100,0,100,'STANDARD','{}'::jsonb,'{}'::jsonb,'t1',?,repeat('e',64),?,?,?,?) returning id
            """, Long.class, key, accountId, draft, "idem-" + key, status, fulfilment, now, now.plusMinutes(15), now, now.plusNanos(key.hashCode() & 0xffff), now);
        int n = 1;
        for (Line l : lines)
            jdbc.update("""
                insert into commerce_order_lines(order_id,line_no,sku_id,sku_code,product_slug,product_name,quantity,unit_gross,vat_rate,original_gross,discount,net,vat,gross)
                values(?,?,?,?,'ful-product',?,?,50,20,50,0,41.67,8.33,50)
                """, id, n++, l.skuId(), l.code(), "Ürün " + l.code(), new BigDecimal(l.qty()));
    }

    private void createStaff(String email, String role) {
        Long id = jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) values(?,?,?,'ACTIVE') returning id", Long.class,
            email, email, passwordEncoder.encode("FulStaffStrongPass-123"));
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values(?,?)", id, role);
    }

    private StaffPrincipal principal(String email) {
        long id = jdbc.queryForObject("select id from staff_accounts where normalized_email=?", Long.class, email);
        var roles = new HashSet<>(jdbc.queryForList("select role from staff_account_roles where staff_account_id=?", String.class, id));
        return new StaffPrincipal(id, email, roles);
    }

    private Cookie login(String email) throws Exception {
        String password = email.equals("ful-admin@example.test") ? "FulAdminStrongPass-123" : "FulStaffStrongPass-123";
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, token())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "password", password)))).andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private Cookie csrf() { return new Cookie(AccountCsrfFilter.COOKIE_NAME, token()); }
    private String token() { return "fulfilment-csrf-token-integration"; }
}
