package com.harf29.commerce.orderhistory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.harf29.commerce.orderhistory.OrderHistoryService.OrderDetail;
import com.harf29.commerce.orderhistory.OrderHistoryService.ShipmentInput;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class OrderHistoryIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add(
            "order-history.operations-token",
            () -> "n16-operations-token-for-integration-test"
        );
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired OrderHistoryService history;
    @Autowired com.harf29.commerce.pricing.PricingService pricing;

    private long alice;
    private long bob;

    @BeforeEach
    void seed() {
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from pricing_coupons where code = 'N16CANCEL'");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");

        alice = account("alice-n16@example.test");
        bob = account("bob-n16@example.test");

        order(alice, "ord_n16_unpaid", "AWAITING_PAYMENT", "119.90");
        order(alice, "ord_n16_paid", "PAID", "229.90");
        order(bob, "ord_n16_bob", "PAID", "339.90");
    }

    @Test
    void customerOnlySeesOwnedOrdersAndCanCancelOnlyUnpaidUnshippedOrder() {
        assertThat(history.list(alice)).extracting("orderKey")
            .containsExactlyInAnyOrder("ord_n16_unpaid", "ord_n16_paid");

        assertThatThrownBy(() -> history.get(alice, "ord_n16_bob"))
            .isInstanceOfSatisfying(OrderHistoryException.class, error ->
                assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND)
            );

        OrderDetail cancelled = history.cancel(alice, "ord_n16_unpaid");
        assertThat(cancelled.order().status()).isEqualTo("CANCELLED");
        assertThat(cancelled.order().fulfilmentStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.cancellationAllowed()).isFalse();
        assertThat(cancelled.events()).extracting("eventType")
            .contains("ORDER_CANCELLED");

        assertThatThrownBy(() -> history.cancel(alice, "ord_n16_paid"))
            .isInstanceOfSatisfying(OrderHistoryException.class, error ->
                assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT)
            );
    }

    @Test
    void cancellingUnpaidOrderReleasesCouponOnce() {
        long couponId = jdbc.queryForObject("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at,
                max_uses, used_count, is_active
            )
            values ('N16CANCEL', 'PERCENT', 10.00, now() - interval '5 minutes',
                    now() + interval '1 hour', 5, 1, true)
            returning id
            """, Long.class);
        jdbc.update("""
            insert into pricing_coupon_redemptions(coupon_id, redemption_key)
            values (?, 'order:ord_n16_unpaid')
            """, couponId);

        history.cancel(alice, "ord_n16_unpaid");
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where id = ?", Integer.class, couponId
        )).isZero();

        // Racing expiry/cancel or a retry must not decrement again.
        assertThat(pricing.releaseCoupon("order:ord_n16_unpaid")).isFalse();
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where id = ?", Integer.class, couponId
        )).isZero();
    }

    @Test
    void shipmentsAreRejectedUnlessOrderIsPaid() {
        order(alice, "ord_n16_review", "PAYMENT_REVIEW", "10.00");
        for (String key : new String[] {"ord_n16_unpaid", "ord_n16_review"}) {
            assertThatThrownBy(() -> history.upsertShipment(
                "n16-operations-token-for-integration-test",
                key,
                new ShipmentInput("pkg-1", "Test Kargo", null, null, "PREPARING")
            )).isInstanceOfSatisfying(OrderHistoryException.class, error ->
                assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT)
            );
        }
        assertThat(jdbc.queryForObject("select count(*) from commerce_shipments", Long.class))
            .isZero();
    }

    @Test
    void operationsTokenControlsMultiPackageTrackingWithoutInventedUrl() {
        assertThatThrownBy(() -> history.upsertShipment(
            "wrong-token",
            "ord_n16_paid",
            new ShipmentInput("pkg-1", "Test Kargo", null, null, "PREPARING")
        )).isInstanceOfSatisfying(OrderHistoryException.class, error ->
            assertThat(error.status()).isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        OrderDetail preparing = history.upsertShipment(
            "n16-operations-token-for-integration-test",
            "ord_n16_paid",
            new ShipmentInput("pkg-1", "Test Kargo", null, null, "PREPARING")
        );
        assertThat(preparing.shipments()).hasSize(1);
        assertThat(preparing.shipments().getFirst().trackingUrl()).isNull();
        assertThat(preparing.order().fulfilmentStatus()).isEqualTo("PREPARING");

        assertThatThrownBy(() -> history.upsertShipment(
            "n16-operations-token-for-integration-test",
            "ord_n16_paid",
            new ShipmentInput("pkg-1", "Test Kargo", null, null, "SHIPPED")
        )).isInstanceOfSatisfying(OrderHistoryException.class, error ->
            assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST)
        );

        assertThatThrownBy(() -> history.upsertShipment(
            "n16-operations-token-for-integration-test",
            "ord_n16_paid",
            new ShipmentInput(
                "pkg-1",
                "Test Kargo",
                "TRK-001",
                "http://unsafe.example.test/track",
                "SHIPPED"
            )
        )).isInstanceOfSatisfying(OrderHistoryException.class, error ->
            assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST)
        );

        OrderDetail shipped = history.upsertShipment(
            "n16-operations-token-for-integration-test",
            "ord_n16_paid",
            new ShipmentInput(
                "pkg-1",
                "Test Kargo",
                "TRK-001",
                "https://carrier.example.test/track/TRK-001",
                "SHIPPED"
            )
        );
        history.upsertShipment(
            "n16-operations-token-for-integration-test",
            "ord_n16_paid",
            new ShipmentInput("pkg-2", "İkinci Kargo", null, null, "PREPARING")
        );

        OrderDetail detail = history.get(alice, "ord_n16_paid");
        assertThat(shipped.order().fulfilmentStatus()).isEqualTo("SHIPPED");
        assertThat(detail.shipments()).hasSize(2);
        assertThat(detail.shipments()).filteredOn(row -> row.packageKey().equals("pkg-1"))
            .singleElement()
            .satisfies(row -> {
                assertThat(row.trackingNumber()).isEqualTo("TRK-001");
                assertThat(row.trackingUrl())
                    .isEqualTo("https://carrier.example.test/track/TRK-001");
            });
        assertThat(detail.events()).extracting("eventType")
            .contains("SHIPMENT_PREPARING", "SHIPMENT_SHIPPED");
        assertThat(detail.cancellationAllowed()).isFalse();
    }

    private long account(String email) {
        Long id = jdbc.queryForObject("""
            insert into customer_accounts(
                email, normalized_email, password_hash, email_verified_at, status
            )
            values (?, ?, 'unused-test-hash', now(), 'ACTIVE')
            returning id
            """, Long.class, email, email);
        return id == null ? 0L : id;
    }

    private void order(long accountId, String orderKey, String status, String total) {
        Long cartId = jdbc.query("""
            select id
            from commerce_carts
            where customer_account_id = ? and status = 'OPEN'
            """, (rs, rowNum) -> rs.getLong("id"), accountId)
            .stream()
            .findFirst()
            .orElseGet(() -> jdbc.queryForObject("""
                insert into commerce_carts(customer_account_id, status)
                values (?, 'OPEN')
                returning id
                """, Long.class, accountId));

        Long checkoutId = jdbc.queryForObject("""
            insert into checkout_drafts(
                account_id, cart_id, shipping_method, terms_version,
                terms_accepted_at, quote_fingerprint, quoted_grand_total,
                step, expires_at, closed_at
            )
            values (
                ?, ?, 'STANDARD', 'terms-n16-v1', now(),
                repeat('a', 64), ?, 'PAYMENT', now() + interval '1 day',
                case when ? = 'AWAITING_PAYMENT' then null else now() end
            )
            returning id
            """, Long.class, accountId, cartId, new BigDecimal(total), status);

        jdbc.update("""
            insert into commerce_orders(
                order_key, account_id, checkout_draft_id, idempotency_key,
                status, currency, merchandise_gross, discount, shipping_gross,
                net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot,
                terms_version, terms_accepted_at, quote_fingerprint,
                reservation_expires_at, paid_at
            )
            values (
                ?, ?, ?, ?, ?, 'TRY', ?, 0, 0,
                ?, 0, ?, 'STANDARD',
                '{}'::jsonb, '{}'::jsonb,
                'terms-n16-v1', now(), repeat('b', 64),
                now() + interval '15 minutes',
                case when ? = 'PAID' then now() else null end
            )
            """,
            orderKey,
            accountId,
            checkoutId,
            "idem-" + orderKey,
            status,
            new BigDecimal(total),
            new BigDecimal(total),
            new BigDecimal(total),
            status
        );
    }
}
