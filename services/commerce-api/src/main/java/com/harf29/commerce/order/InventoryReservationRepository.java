package com.harf29.commerce.order;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InventoryReservationRepository {
    private final JdbcTemplate jdbc;

    private final com.harf29.commerce.search.SearchIndexOutboxRepository searchOutbox;

    public InventoryReservationRepository(
        JdbcTemplate jdbc,
        com.harf29.commerce.search.SearchIndexOutboxRepository searchOutbox
    ) {
        this.jdbc = jdbc;
        this.searchOutbox = searchOutbox;
    }

    public void reserve(
        long orderId,
        long skuId,
        BigDecimal quantity,
        OffsetDateTime expiresAt
    ) {
        BigDecimal stock = jdbc.queryForObject("""
            select stock_quantity
            from catalog_skus
            where id = ? and is_active = true
            for update
            """, BigDecimal.class, skuId);

        if (stock == null) {
            throw new OrderException(
                org.springframework.http.HttpStatus.CONFLICT,
                "SKU satışa açık değil."
            );
        }

        BigDecimal held = jdbc.queryForObject("""
            select coalesce(sum(quantity), 0)
            from inventory_reservations
            where sku_id = ?
              and status = 'HELD'
              and expires_at > now()
            """, BigDecimal.class, skuId);
        if (held == null) held = BigDecimal.ZERO;

        if (stock.subtract(held).compareTo(quantity) < 0) {
            throw new OrderException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Stok başka bir checkout tarafından rezerve edildi."
            );
        }

        jdbc.update("""
            insert into inventory_reservations(
                order_id, sku_id, quantity, status, expires_at
            )
            values (?, ?, ?, 'HELD', ?)
            """, orderId, skuId, quantity, expiresAt);
    }

    public List<ReservationRow> list(long orderId) {
        return jdbc.query("""
            select id, order_id, sku_id, quantity, status, expires_at,
                   consumed_at, released_at, created_at, updated_at
            from inventory_reservations
            where order_id = ?
            order by sku_id
            """, this::map, orderId);
    }

    public boolean allHeldAndUnexpired(long orderId, OffsetDateTime now) {
        Integer total = jdbc.queryForObject(
            "select count(*) from inventory_reservations where order_id = ?",
            Integer.class,
            orderId
        );
        Integer valid = jdbc.queryForObject("""
            select count(*)
            from inventory_reservations
            where order_id = ?
              and status = 'HELD'
              and expires_at > ?
            """, Integer.class, orderId, now);
        return total != null && total > 0 && total.equals(valid);
    }

    public void consume(long orderId, OffsetDateTime now) {
        List<ReservationRow> held = jdbc.query("""
            select id, order_id, sku_id, quantity, status, expires_at,
                   consumed_at, released_at, created_at, updated_at
            from inventory_reservations
            where order_id = ? and status = 'HELD' and expires_at > ?
            order by sku_id
            for update
            """, this::map, orderId, now);

        if (held.isEmpty()) {
            throw new OrderException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Geçerli stok rezervasyonu bulunamadı."
            );
        }

        for (ReservationRow reservation : held) {
            int stockChanged = jdbc.update("""
                update catalog_skus
                set stock_quantity = stock_quantity - ?, updated_at = now()
                where id = ? and stock_quantity >= ?
                """,
                reservation.quantity(),
                reservation.skuId(),
                reservation.quantity()
            );
            if (stockChanged != 1) {
                throw new OrderException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "Rezervasyon tüketilirken stok değişti."
                );
            }
            Long productId = jdbc.queryForObject(
                "select product_id from catalog_skus where id = ?",
                Long.class,
                reservation.skuId()
            );
            if (productId != null) {
                searchOutbox.enqueue(productId);
            }
        }

        int changed = jdbc.update("""
            update inventory_reservations
            set status = 'CONSUMED', consumed_at = ?, updated_at = now()
            where order_id = ? and status = 'HELD' and expires_at > ?
            """, now, orderId, now);
        if (changed != held.size()) {
            throw new OrderException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Rezervasyon tüketimi tamamlanamadı."
            );
        }
    }

    public boolean expireOrderIfDue(long orderId, OffsetDateTime now) {
        int changed = jdbc.update("""
            update inventory_reservations
            set status = 'EXPIRED', released_at = ?, updated_at = now()
            where order_id = ? and status = 'HELD' and expires_at <= ?
            """, now, orderId, now);
        return changed > 0;
    }

    public void expireAllHeld(long orderId, OffsetDateTime now) {
        jdbc.update("""
            update inventory_reservations
            set status = 'EXPIRED', released_at = ?, updated_at = now()
            where order_id = ? and status = 'HELD'
            """, now, orderId);
    }

    public List<Long> expireDue(OffsetDateTime now, int limit) {
        return jdbc.query("""
            with due as (
                select id
                from inventory_reservations
                where status = 'HELD' and expires_at <= ?
                order by expires_at, id
                for update skip locked
                limit ?
            )
            update inventory_reservations r
            set status = 'EXPIRED', released_at = ?, updated_at = now()
            from due
            where r.id = due.id
            returning r.order_id
            """, (rs, rowNum) -> rs.getLong(1), now, limit, now);
    }

    private ReservationRow map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new ReservationRow(
            rs.getLong("id"),
            rs.getLong("order_id"),
            rs.getLong("sku_id"),
            rs.getBigDecimal("quantity"),
            rs.getString("status"),
            rs.getObject("expires_at", OffsetDateTime.class),
            rs.getObject("consumed_at", OffsetDateTime.class),
            rs.getObject("released_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    public record ReservationRow(
        long id,
        long orderId,
        long skuId,
        BigDecimal quantity,
        String status,
        OffsetDateTime expiresAt,
        OffsetDateTime consumedAt,
        OffsetDateTime releasedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
