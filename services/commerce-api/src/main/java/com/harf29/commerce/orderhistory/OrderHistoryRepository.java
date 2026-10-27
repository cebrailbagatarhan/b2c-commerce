package com.harf29.commerce.orderhistory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrderHistoryRepository {
    private final JdbcTemplate jdbc;

    public OrderHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<OrderSummaryRow> list(long accountId) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, grand_total,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where account_id = ?
            order by created_at desc, id desc
            """, (rs, rowNum) -> new OrderSummaryRow(
                rs.getLong("id"),
                rs.getString("order_key"),
                rs.getString("status"),
                rs.getString("fulfilment_status"),
                rs.getString("currency"),
                rs.getBigDecimal("grand_total"),
                rs.getObject("reservation_expires_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), accountId);
    }

    public Optional<OrderSummaryRow> findOwned(long accountId, String orderKey) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, grand_total,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where account_id = ? and order_key = ?
            """, (rs, rowNum) -> new OrderSummaryRow(
                rs.getLong("id"),
                rs.getString("order_key"),
                rs.getString("status"),
                rs.getString("fulfilment_status"),
                rs.getString("currency"),
                rs.getBigDecimal("grand_total"),
                rs.getObject("reservation_expires_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), accountId, orderKey).stream().findFirst();
    }

    public Optional<OrderSummaryRow> findByKey(String orderKey) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, grand_total,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where order_key = ?
            """, (rs, rowNum) -> new OrderSummaryRow(
                rs.getLong("id"),
                rs.getString("order_key"),
                rs.getString("status"),
                rs.getString("fulfilment_status"),
                rs.getString("currency"),
                rs.getBigDecimal("grand_total"),
                rs.getObject("reservation_expires_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), orderKey).stream().findFirst();
    }

    public Optional<OrderSummaryRow> lockByKey(String orderKey) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, grand_total,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where order_key = ?
            for update
            """, (rs, rowNum) -> new OrderSummaryRow(
                rs.getLong("id"),
                rs.getString("order_key"),
                rs.getString("status"),
                rs.getString("fulfilment_status"),
                rs.getString("currency"),
                rs.getBigDecimal("grand_total"),
                rs.getObject("reservation_expires_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), orderKey).stream().findFirst();
    }

    public OrderSummaryRow lockOwned(long accountId, String orderKey) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, grand_total,
                   reservation_expires_at, paid_at, created_at, updated_at
            from commerce_orders
            where account_id = ? and order_key = ?
            for update
            """, (rs, rowNum) -> new OrderSummaryRow(
                rs.getLong("id"),
                rs.getString("order_key"),
                rs.getString("status"),
                rs.getString("fulfilment_status"),
                rs.getString("currency"),
                rs.getBigDecimal("grand_total"),
                rs.getObject("reservation_expires_at", OffsetDateTime.class),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), accountId, orderKey).stream().findFirst()
            .orElseThrow(() -> new OrderHistoryException(
                org.springframework.http.HttpStatus.NOT_FOUND,
                "Sipariş bulunamadı."
            ));
    }

    public List<OrderLineRow> lines(long orderId) {
        return jdbc.query("""
            select line_no, sku_code, product_slug, product_name, quantity,
                   unit_gross, vat_rate, discount, vat, gross, sale_unit, package_quantity,
                   promotion_name, promotion_discount
            from commerce_order_lines
            where order_id = ?
            order by line_no
            """, (rs, rowNum) -> new OrderLineRow(
                rs.getInt("line_no"),
                rs.getString("sku_code"),
                rs.getString("product_slug"),
                rs.getString("product_name"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("unit_gross"),
                rs.getBigDecimal("vat_rate"),
                rs.getBigDecimal("discount"),
                rs.getBigDecimal("vat"),
                rs.getBigDecimal("gross"),
                rs.getString("sale_unit"),
                rs.getBigDecimal("package_quantity"),
                rs.getString("promotion_name"),
                rs.getBigDecimal("promotion_discount")
            ), orderId);
    }

    public List<OrderEventRow> events(long orderId) {
        return jdbc.query("""
            select event_type, actor_type, message, metadata::text as metadata, created_at
            from commerce_order_events
            where order_id = ?
            order by created_at, id
            """, (rs, rowNum) -> new OrderEventRow(
                rs.getString("event_type"),
                rs.getString("actor_type"),
                rs.getString("message"),
                rs.getString("metadata"),
                rs.getObject("created_at", OffsetDateTime.class)
            ), orderId);
    }

    public List<ShipmentRow> shipments(long orderId) {
        return jdbc.query("""
            select id, package_key, carrier_name, tracking_number, tracking_url,
                   status, shipped_at, delivered_at, created_at, updated_at
            from commerce_shipments
            where order_id = ?
            order by created_at, id
            """, (rs, rowNum) -> new ShipmentRow(
                rs.getLong("id"),
                rs.getString("package_key"),
                rs.getString("carrier_name"),
                rs.getString("tracking_number"),
                rs.getString("tracking_url"),
                rs.getString("status"),
                rs.getObject("shipped_at", OffsetDateTime.class),
                rs.getObject("delivered_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ), orderId);
    }

    public long checkoutDraftId(long orderId) {
        Long draftId = jdbc.queryForObject(
            "select checkout_draft_id from commerce_orders where id = ?",
            Long.class,
            orderId
        );
        if (draftId == null) {
            throw new OrderHistoryException(
                org.springframework.http.HttpStatus.NOT_FOUND,
                "Sipariş checkout kaydı bulunamadı."
            );
        }
        return draftId;
    }

    public boolean hasShippedPackage(long orderId) {
        Boolean value = jdbc.queryForObject("""
            select exists(
                select 1 from commerce_shipments
                where order_id = ? and status in ('SHIPPED','DELIVERED')
            )
            """, Boolean.class, orderId);
        return Boolean.TRUE.equals(value);
    }

    public void cancelUnpaid(long orderId) {
        int changed = jdbc.update("""
            update commerce_orders
            set status = 'CANCELLED',
                fulfilment_status = 'CANCELLED',
                updated_at = now()
            where id = ? and status = 'AWAITING_PAYMENT'
            """, orderId);
        if (changed != 1) {
            throw new OrderHistoryException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Bu sipariş otomatik iptal edilemez."
            );
        }
        jdbc.update("""
            update inventory_reservations
            set status = 'RELEASED', released_at = now(), updated_at = now()
            where order_id = ? and status = 'HELD'
            """, orderId);
        jdbc.update("""
            update payment_attempts
            set status = 'CANCELLED', updated_at = now()
            where order_id = ? and status in ('CREATED','PENDING_PROVIDER')
            """, orderId);
    }

    public ShipmentRow upsertShipment(
        long orderId,
        String packageKey,
        String carrierName,
        String trackingNumber,
        String trackingUrl,
        String status
    ) {
        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        return jdbc.queryForObject("""
            insert into commerce_shipments(
                order_id, package_key, carrier_name, tracking_number,
                tracking_url, status, shipped_at, delivered_at
            )
            values (
                ?, ?, ?, ?, ?, ?,
                case when ? in ('SHIPPED','DELIVERED') then ? else null end,
                case when ? = 'DELIVERED' then ? else null end
            )
            on conflict (order_id, package_key) do update
            set carrier_name = excluded.carrier_name,
                tracking_number = excluded.tracking_number,
                tracking_url = excluded.tracking_url,
                status = excluded.status,
                shipped_at = case
                    when excluded.status in ('SHIPPED','DELIVERED')
                    then coalesce(commerce_shipments.shipped_at, excluded.shipped_at)
                    else commerce_shipments.shipped_at
                end,
                delivered_at = case
                    when excluded.status = 'DELIVERED'
                    then coalesce(commerce_shipments.delivered_at, excluded.delivered_at)
                    else commerce_shipments.delivered_at
                end,
                updated_at = now()
            returning id, package_key, carrier_name, tracking_number, tracking_url,
                      status, shipped_at, delivered_at, created_at, updated_at
            """,
            (rs, rowNum) -> new ShipmentRow(
                rs.getLong("id"),
                rs.getString("package_key"),
                rs.getString("carrier_name"),
                rs.getString("tracking_number"),
                rs.getString("tracking_url"),
                rs.getString("status"),
                rs.getObject("shipped_at", OffsetDateTime.class),
                rs.getObject("delivered_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            ),
            orderId, packageKey, carrierName, emptyToNull(trackingNumber),
            emptyToNull(trackingUrl), status, status, now, status, now
        );
    }

    public void updateFulfilment(long orderId) {
        jdbc.update("""
            update commerce_orders o
            set fulfilment_status = case
                when exists (
                    select 1 from commerce_shipments s
                    where s.order_id = o.id and s.status = 'DELIVERED'
                ) and not exists (
                    select 1 from commerce_shipments s
                    where s.order_id = o.id and s.status not in ('DELIVERED','CANCELLED')
                ) then 'DELIVERED'
                when exists (
                    select 1 from commerce_shipments s
                    where s.order_id = o.id and s.status = 'SHIPPED'
                ) then 'SHIPPED'
                when exists (
                    select 1 from commerce_shipments s
                    where s.order_id = o.id and s.status = 'PREPARING'
                ) then 'PREPARING'
                else fulfilment_status
            end,
            updated_at = now()
            where o.id = ?
            """, orderId);
    }

    public void addEvent(
        long orderId,
        String eventType,
        String actorType,
        String message,
        String metadataJson
    ) {
        jdbc.update("""
            insert into commerce_order_events(
                order_id, event_type, actor_type, message, metadata
            )
            values (?, ?, ?, ?, ?::jsonb)
            """, orderId, eventType, actorType, message, metadataJson);
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record OrderSummaryRow(
        long id,
        String orderKey,
        String status,
        String fulfilmentStatus,
        String currency,
        BigDecimal grandTotal,
        OffsetDateTime reservationExpiresAt,
        OffsetDateTime paidAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}

    public record OrderLineRow(
        int lineNo,
        String skuCode,
        String productSlug,
        String productName,
        BigDecimal quantity,
        BigDecimal unitGross,
        BigDecimal vatRate,
        BigDecimal discount,
        BigDecimal vat,
        BigDecimal gross,
        String saleUnit,
        BigDecimal packageQuantity,
        String promotionName,
        BigDecimal promotionDiscount
    ) {}

    public record OrderEventRow(
        String eventType,
        String actorType,
        String message,
        String metadataJson,
        OffsetDateTime createdAt
    ) {}

    public record ShipmentRow(
        long id,
        String packageKey,
        String carrierName,
        String trackingNumber,
        String trackingUrl,
        String status,
        OffsetDateTime shippedAt,
        OffsetDateTime deliveredAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
