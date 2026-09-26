package com.harf29.commerce.operations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OperationsAnalyticsRepository {
    private final JdbcTemplate jdbc;

    public OperationsAnalyticsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MemberRow> members(int limit) {
        return jdbc.query("""
            select a.id, a.email, a.status, a.email_verified_at, a.created_at,
                   access.last_login_at, access.failed_login_30d,
                   sales.paid_orders, sales.paid_revenue
            from customer_accounts a
            left join lateral (
                select
                    max(created_at) filter (where event_type = 'LOGIN_SUCCEEDED') as last_login_at,
                    count(*) filter (
                        where event_type = 'LOGIN_FAILED'
                          and created_at >= now() - interval '30 days'
                    ) as failed_login_30d
                from customer_access_events e
                where e.account_id = a.id
            ) access on true
            left join lateral (
                select
                    count(*) as paid_orders,
                    coalesce(sum(grand_total), 0) as paid_revenue
                from commerce_orders o
                where o.account_id = a.id
                  and o.status = 'PAID'
            ) sales on true
            order by a.created_at desc, a.id desc
            limit ?
            """,
            (rs, rowNum) -> new MemberRow(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("status"),
                rs.getObject("email_verified_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("last_login_at", OffsetDateTime.class),
                rs.getLong("failed_login_30d"),
                rs.getLong("paid_orders"),
                rs.getBigDecimal("paid_revenue")
            ),
            bounded(limit)
        );
    }

    public Optional<MemberRow> member(long accountId) {
        return jdbc.query("""
            select a.id, a.email, a.status, a.email_verified_at, a.created_at,
                   access.last_login_at, access.failed_login_30d,
                   sales.paid_orders, sales.paid_revenue
            from customer_accounts a
            left join lateral (
                select
                    max(created_at) filter (where event_type = 'LOGIN_SUCCEEDED') as last_login_at,
                    count(*) filter (
                        where event_type = 'LOGIN_FAILED'
                          and created_at >= now() - interval '30 days'
                    ) as failed_login_30d
                from customer_access_events e
                where e.account_id = a.id
            ) access on true
            left join lateral (
                select
                    count(*) as paid_orders,
                    coalesce(sum(grand_total), 0) as paid_revenue
                from commerce_orders o
                where o.account_id = a.id
                  and o.status = 'PAID'
            ) sales on true
            where a.id = ?
            """,
            (rs, rowNum) -> new MemberRow(
                rs.getLong("id"),
                rs.getString("email"),
                rs.getString("status"),
                rs.getObject("email_verified_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("last_login_at", OffsetDateTime.class),
                rs.getLong("failed_login_30d"),
                rs.getLong("paid_orders"),
                rs.getBigDecimal("paid_revenue")
            ),
            accountId
        ).stream().findFirst();
    }

    public List<AccessEventRow> accessEvents(long accountId, int limit) {
        return jdbc.query("""
            select event_type, created_at
            from customer_access_events
            where account_id = ?
            order by created_at desc, id desc
            limit ?
            """,
            (rs, rowNum) -> new AccessEventRow(
                rs.getString("event_type"),
                rs.getObject("created_at", OffsetDateTime.class)
            ),
            accountId,
            bounded(limit)
        );
    }

    public List<OrderOpsRow> orders(Integer accountId, int limit) {
        if (accountId == null) {
            return jdbc.query("""
                select o.order_key, o.account_id, a.email, o.status,
                       o.fulfilment_status, o.currency, o.grand_total,
                       o.paid_at, o.created_at
                from commerce_orders o
                join customer_accounts a on a.id = o.account_id
                order by o.created_at desc, o.id desc
                limit ?
                """, this::mapOrder, bounded(limit));
        }
        return jdbc.query("""
            select o.order_key, o.account_id, a.email, o.status,
                   o.fulfilment_status, o.currency, o.grand_total,
                   o.paid_at, o.created_at
            from commerce_orders o
            join customer_accounts a on a.id = o.account_id
            where o.account_id = ?
            order by o.created_at desc, o.id desc
            limit ?
            """, this::mapOrder, accountId, bounded(limit));
    }

    public Overview overview() {
        return jdbc.queryForObject("""
            select
                (select count(*) from customer_accounts) as members_total,
                (select count(*) from customer_accounts where email_verified_at is not null) as members_verified,
                (select count(distinct account_id)
                   from customer_access_events
                  where event_type = 'LOGIN_SUCCEEDED'
                    and created_at >= now() - interval '7 days') as active_members_7d,
                (select count(*)
                   from customer_access_events
                  where event_type = 'LOGIN_SUCCEEDED'
                    and created_at >= now() - interval '7 days') as logins_7d,
                (select count(*) from commerce_orders
                  where status = 'PAID' and paid_at >= now() - interval '7 days') as paid_orders_7d,
                (select coalesce(sum(grand_total),0) from commerce_orders
                  where status = 'PAID' and paid_at >= now() - interval '7 days') as revenue_7d,
                (select count(*) from commerce_orders
                  where status = 'PAID' and paid_at >= now() - interval '30 days') as paid_orders_30d,
                (select coalesce(sum(grand_total),0) from commerce_orders
                  where status = 'PAID' and paid_at >= now() - interval '30 days') as revenue_30d
            """,
            (rs, rowNum) -> new Overview(
                rs.getLong("members_total"),
                rs.getLong("members_verified"),
                rs.getLong("active_members_7d"),
                rs.getLong("logins_7d"),
                rs.getLong("paid_orders_7d"),
                rs.getBigDecimal("revenue_7d"),
                rs.getLong("paid_orders_30d"),
                rs.getBigDecimal("revenue_30d")
            )
        );
    }

    public List<DailySalesRow> dailySales(int days) {
        return jdbc.query("""
            select (paid_at at time zone 'Europe/Istanbul')::date as sales_day,
                   count(*) as order_count,
                   coalesce(sum(grand_total),0) as revenue
            from commerce_orders
            where status = 'PAID'
              and paid_at >= now() - (? * interval '1 day')
            group by sales_day
            order by sales_day
            """,
            (rs, rowNum) -> new DailySalesRow(
                rs.getObject("sales_day", LocalDate.class),
                rs.getLong("order_count"),
                rs.getBigDecimal("revenue")
            ),
            Math.max(1, Math.min(days, 365))
        );
    }

    public List<DemandFactRow> demandFacts(int limit) {
        return jdbc.query("""
            select l.sku_code,
                   max(l.product_name) as product_name,
                   max(s.stock_quantity) as stock_quantity,
                   coalesce(sum(l.quantity) filter (
                       where o.paid_at >= now() - interval '7 days'
                   ),0) as units_7d,
                   coalesce(sum(l.quantity) filter (
                       where o.paid_at >= now() - interval '30 days'
                   ),0) as units_30d,
                   min(o.paid_at) as first_paid_at,
                   count(distinct o.id) filter (
                       where o.paid_at >= now() - interval '30 days'
                   ) as paid_orders_30d
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            join catalog_skus s on s.id = l.sku_id
            where o.status = 'PAID'
              and o.paid_at >= now() - interval '60 days'
            group by l.sku_code
            order by units_30d desc, l.sku_code
            limit ?
            """,
            (rs, rowNum) -> new DemandFactRow(
                rs.getString("sku_code"),
                rs.getString("product_name"),
                rs.getBigDecimal("stock_quantity"),
                rs.getBigDecimal("units_7d"),
                rs.getBigDecimal("units_30d"),
                rs.getObject("first_paid_at", OffsetDateTime.class),
                rs.getLong("paid_orders_30d")
            ),
            bounded(limit)
        );
    }

    private OrderOpsRow mapOrder(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OrderOpsRow(
            rs.getString("order_key"),
            rs.getLong("account_id"),
            rs.getString("email"),
            rs.getString("status"),
            rs.getString("fulfilment_status"),
            rs.getString("currency"),
            rs.getBigDecimal("grand_total"),
            rs.getObject("paid_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    private int bounded(int limit) {
        return Math.max(1, Math.min(limit, 500));
    }

    public record MemberRow(
        long accountId,
        String email,
        String status,
        OffsetDateTime emailVerifiedAt,
        OffsetDateTime createdAt,
        OffsetDateTime lastLoginAt,
        long failedLogin30d,
        long paidOrders,
        BigDecimal paidRevenue
    ) {}

    public record AccessEventRow(String eventType, OffsetDateTime createdAt) {}

    public record OrderOpsRow(
        String orderKey,
        long accountId,
        String email,
        String status,
        String fulfilmentStatus,
        String currency,
        BigDecimal grandTotal,
        OffsetDateTime paidAt,
        OffsetDateTime createdAt
    ) {}

    public record Overview(
        long membersTotal,
        long membersVerified,
        long activeMembers7d,
        long logins7d,
        long paidOrders7d,
        BigDecimal revenue7d,
        long paidOrders30d,
        BigDecimal revenue30d
    ) {}

    public record DailySalesRow(LocalDate day, long orderCount, BigDecimal revenue) {}

    public record DemandFactRow(
        String skuCode,
        String productName,
        BigDecimal stockQuantity,
        BigDecimal units7d,
        BigDecimal units30d,
        OffsetDateTime firstPaidAt,
        long paidOrders30d
    ) {}
}
