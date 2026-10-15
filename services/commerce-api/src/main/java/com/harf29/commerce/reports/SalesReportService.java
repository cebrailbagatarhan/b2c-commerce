package com.harf29.commerce.reports;

import static com.harf29.commerce.reports.SalesReportModels.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Sales reports over immutable order and order-line snapshots.
 *
 * <p>Definitions (also shown in the admin UI):
 * <ul>
 *   <li>Only orders with status PAID are counted, dated by {@code paid_at} in Europe/Istanbul.
 *       CANCELLED, EXPIRED, AWAITING_PAYMENT and PAYMENT_REVIEW orders are excluded (their number
 *       is reported separately as {@code excludedOrders}, dated by {@code created_at}).</li>
 *   <li>gross = order grand total (KDV dahil, kupon indirimi düşülmüş, kargo dahil); net = KDV hariç
 *       (kargo dahil); tax = KDV; discount = otomatik kampanya + kupon indirimi (KDV dahil; kampanya payı promotionDiscount); shipping = kargo (KDV dahil);
 *       merchandise = indirim öncesi ürün toplamı (KDV dahil).</li>
 *   <li>Category/brand/product tables use order-line snapshots (indirim sonrası satır tutarı; kargo
 *       dağıtılmaz). Category is the product's primary category and brand the product's brand at
 *       report time; amounts never come from live catalog prices.</li>
 *   <li>Return rate = quantity in return requests (SUBMITTED, APPROVED, RECEIVED; REJECTED and
 *       WITHDRAWN excluded) / quantity sold, for lines of orders paid in the range.</li>
 * </ul>
 */
@Service
public class SalesReportService {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");
    private static final String TZ = "'Europe/Istanbul'";

    private final JdbcTemplate jdbc;

    public SalesReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String bucket(Grouping grouping, String column) {
        // unit comes from a closed enum, never from user input.
        return "date_trunc('" + grouping.unit + "', " + column + " at time zone " + TZ + ")::date";
    }

    private static OffsetDateTime utc(java.time.Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Overview overview(Query q) {
        Grouping g = q.grouping();
        Map<LocalDate, Period> found = new LinkedHashMap<>();
        jdbc.query("""
            select %s as period, count(*) as orders,
                   coalesce(sum(o.merchandise_gross), 0) as merchandise,
                   coalesce(sum(o.discount), 0) as discount,
                   coalesce(sum(o.promotion_discount), 0) as promotion_discount,
                   coalesce(sum(o.shipping_gross), 0) as shipping,
                   coalesce(sum(o.net_total), 0) as net,
                   coalesce(sum(o.vat_total), 0) as tax,
                   coalesce(sum(o.grand_total), 0) as gross
            from commerce_orders o
            where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
            group by 1
            """.formatted(bucket(g, "o.paid_at")),
            rs -> {
                LocalDate period = rs.getObject("period", LocalDate.class);
                long orders = rs.getLong("orders");
                BigDecimal gross = rs.getBigDecimal("gross");
                found.put(period, new Period(period, orders, rs.getBigDecimal("merchandise"),
                    rs.getBigDecimal("discount"), rs.getBigDecimal("shipping"), rs.getBigDecimal("net"),
                    rs.getBigDecimal("tax"), gross, average(gross, orders), 0, 0,
                    rs.getBigDecimal("promotion_discount")));
            },
            utc(q.start()), utc(q.endExclusive()));

        Map<LocalDate, long[]> customersByPeriod = new LinkedHashMap<>();
        jdbc.query("""
            with in_range as (
                select o.account_id, %s as period
                from commerce_orders o
                where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
                group by 1, 2
            ), firsts as (
                select o.account_id, min(o.paid_at) as first_at
                from commerce_orders o
                where o.status = 'PAID' and o.account_id in (select account_id from in_range)
                group by o.account_id
            )
            select r.period,
                   count(*) filter (where %s = r.period) as new_customers,
                   count(*) filter (where %s <> r.period) as returning_customers
            from in_range r join firsts f on f.account_id = r.account_id
            group by r.period
            """.formatted(bucket(g, "o.paid_at"), bucket(g, "f.first_at"), bucket(g, "f.first_at")),
            rs -> {
                customersByPeriod.put(rs.getObject("period", LocalDate.class),
                    new long[] {rs.getLong("new_customers"), rs.getLong("returning_customers")});
            },
            utc(q.start()), utc(q.endExclusive()));

        List<Period> series = new ArrayList<>();
        long orders = 0;
        BigDecimal merchandise = ZERO_MONEY, discount = ZERO_MONEY, shipping = ZERO_MONEY;
        BigDecimal promotionDiscount = ZERO_MONEY;
        BigDecimal net = ZERO_MONEY, tax = ZERO_MONEY, gross = ZERO_MONEY;
        for (LocalDate p = g.periodStart(q.from()); !p.isAfter(q.to()); p = g.next(p)) {
            Period base = found.get(p);
            long[] c = customersByPeriod.getOrDefault(p, new long[] {0, 0});
            Period row = base == null
                ? new Period(p, 0, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, ZERO_MONEY, c[0], c[1], ZERO_MONEY)
                : new Period(p, base.orders(), base.merchandise(), base.discount(), base.shipping(), base.net(),
                    base.tax(), base.gross(), base.averageOrderValue(), c[0], c[1], base.promotionDiscount());
            series.add(row);
            orders += row.orders();
            merchandise = merchandise.add(row.merchandise());
            discount = discount.add(row.discount());
            promotionDiscount = promotionDiscount.add(row.promotionDiscount());
            shipping = shipping.add(row.shipping());
            net = net.add(row.net());
            tax = tax.add(row.tax());
            gross = gross.add(row.gross());
        }
        Totals totals = new Totals(orders, merchandise, discount, shipping, net, tax, gross,
            average(gross, orders), average(net, orders), promotionDiscount);

        long[] customers = jdbc.query("""
            with in_range as (
                select distinct o.account_id from commerce_orders o
                where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
            ), firsts as (
                select o.account_id, min(o.paid_at) as first_at
                from commerce_orders o
                where o.status = 'PAID' and o.account_id in (select account_id from in_range)
                group by o.account_id
            )
            select count(*) filter (where first_at >= ?) as new_customers,
                   count(*) filter (where first_at < ?) as returning_customers
            from firsts
            """,
            rs -> rs.next() ? new long[] {rs.getLong(1), rs.getLong(2)} : new long[] {0, 0},
            utc(q.start()), utc(q.endExclusive()), utc(q.start()), utc(q.start()));

        Map<String, Long> excluded = new LinkedHashMap<>();
        for (String status : List.of("AWAITING_PAYMENT", "PAYMENT_REVIEW", "CANCELLED", "EXPIRED")) excluded.put(status, 0L);
        jdbc.query("""
            select status, count(*) as n from commerce_orders
            where status <> 'PAID' and created_at >= ? and created_at < ?
            group by status
            """,
            rs -> { excluded.put(rs.getString("status"), rs.getLong("n")); },
            utc(q.start()), utc(q.endExclusive()));

        return new Overview(q.meta(), totals, series,
            new Customers(customers[0], customers[1], customers[0] + customers[1]), excluded);
    }

    public enum DimensionKind { CATEGORY, BRAND, PRODUCT }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dimension dimension(Query q, DimensionKind kind) {
        String select, joins, group, orderTie;
        switch (kind) {
            case CATEGORY -> {
                select = "c.id as key_id, null::text as code, coalesce(c.name, 'Kategorisiz') as label";
                joins = """
                    left join catalog_skus s on s.id = l.sku_id
                    left join catalog_product_categories pc on pc.product_id = s.product_id and pc.is_primary
                    left join catalog_categories c on c.id = pc.category_id
                    """;
                group = "c.id, c.name";
                orderTie = "label";
            }
            case BRAND -> {
                select = "b.id as key_id, null::text as code, coalesce(b.name, 'Markasız') as label";
                joins = """
                    left join catalog_skus s on s.id = l.sku_id
                    left join catalog_products p on p.id = s.product_id
                    left join catalog_brands b on b.id = p.brand_id
                    """;
                group = "b.id, b.name";
                orderTie = "label";
            }
            default -> {
                select = """
                    l.sku_id as key_id,
                    (array_agg(l.sku_code order by o.paid_at desc, o.id desc))[1] as code,
                    (array_agg(l.product_name order by o.paid_at desc, o.id desc))[1] as label
                    """;
                joins = "";
                group = "l.sku_id";
                orderTie = "key_id";
            }
        }
        List<DimensionRow> all = jdbc.query("""
            select %s,
                   sum(l.quantity) as quantity,
                   count(distinct o.id) as orders,
                   sum(l.original_gross) as merchandise,
                   sum(l.discount) as discount,
                   sum(l.net) as net,
                   sum(l.vat) as tax,
                   sum(l.gross) as gross
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            %s
            where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
            group by %s
            order by gross desc, %s
            """.formatted(select, joins, group, orderTie),
            (rs, n) -> new DimensionRow(
                rs.getObject("key_id", Long.class), rs.getString("code"), rs.getString("label"), false,
                rs.getBigDecimal("quantity"), rs.getLong("orders"), rs.getBigDecimal("merchandise"),
                rs.getBigDecimal("discount"), rs.getBigDecimal("net"), rs.getBigDecimal("tax"),
                rs.getBigDecimal("gross"), null),
            utc(q.start()), utc(q.endExclusive()));

        BigDecimal total = all.stream().map(DimensionRow::gross).reduce(ZERO_MONEY, BigDecimal::add);
        List<DimensionRow> rows = new ArrayList<>();
        for (DimensionRow row : all.stream().limit(q.top()).toList()) rows.add(withShare(row, total));
        if (all.size() > q.top()) {
            List<DimensionRow> rest = all.subList(q.top(), all.size());
            DimensionRow other = new DimensionRow(null, null, "Diğer (" + rest.size() + ")", true,
                sum(rest, DimensionRow::quantity), null, sum(rest, DimensionRow::merchandise),
                sum(rest, DimensionRow::discount), sum(rest, DimensionRow::net), sum(rest, DimensionRow::tax),
                sum(rest, DimensionRow::gross), null);
            rows.add(withShare(other, total));
        }
        return new Dimension(q.meta(), kind.name().toLowerCase(java.util.Locale.ROOT), total, all.size(), rows);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Promotions promotions(Query q) {
        List<PromotionRow> rows = jdbc.query("""
            select op.promotion_id, op.promotion_name, op.promo_type,
                   count(distinct op.order_id) as orders, sum(op.discount) as discount
            from commerce_order_promotions op
            join commerce_orders o on o.id = op.order_id
            where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
            group by op.promotion_id, op.promotion_name, op.promo_type
            order by discount desc, op.promotion_id, op.promotion_name
            limit 200
            """,
            (rs, n) -> {
                long orders = rs.getLong("orders");
                BigDecimal discount = rs.getBigDecimal("discount");
                return new PromotionRow(rs.getLong("promotion_id"), rs.getString("promotion_name"),
                    rs.getString("promo_type"), orders, discount, average(discount, orders));
            },
            utc(q.start()), utc(q.endExclusive()));
        Long paid = jdbc.queryForObject("""
            select count(*) from commerce_orders where status = 'PAID' and paid_at >= ? and paid_at < ?
            """, Long.class, utc(q.start()), utc(q.endExclusive()));
        Long withPromotion = jdbc.queryForObject("""
            select count(*) from commerce_orders
            where status = 'PAID' and paid_at >= ? and paid_at < ? and promotion_discount > 0
            """, Long.class, utc(q.start()), utc(q.endExclusive()));
        BigDecimal totalDiscount = jdbc.queryForObject("""
            select coalesce(sum(promotion_discount), 0) from commerce_orders
            where status = 'PAID' and paid_at >= ? and paid_at < ?
            """, BigDecimal.class, utc(q.start()), utc(q.endExclusive()));
        long paidOrders = paid == null ? 0 : paid;
        long promotionOrders = withPromotion == null ? 0 : withPromotion;
        BigDecimal share = paidOrders == 0 ? ZERO_MONEY
            : BigDecimal.valueOf(promotionOrders).multiply(HUNDRED).divide(BigDecimal.valueOf(paidOrders), 2, RoundingMode.HALF_UP);
        return new Promotions(q.meta(), paidOrders, promotionOrders, share,
            totalDiscount == null ? ZERO_MONEY : totalDiscount, rows);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Coupons coupons(Query q) {
        List<CouponRow> rows = jdbc.query("""
            select o.coupon_code, max(c.discount_type) as discount_type, max(c.discount_value) as discount_value,
                   count(*) as orders, sum(o.discount - o.promotion_discount) as discount, sum(o.merchandise_gross) as merchandise,
                   sum(o.net_total) as net, sum(o.grand_total) as gross
            from commerce_orders o
            left join pricing_coupons c on c.code = o.coupon_code
            where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ? and o.coupon_code is not null
            group by o.coupon_code
            order by discount desc, o.coupon_code
            limit 200
            """,
            (rs, n) -> {
                long orders = rs.getLong("orders");
                BigDecimal discount = rs.getBigDecimal("discount");
                return new CouponRow(rs.getString("coupon_code"), rs.getString("discount_type"),
                    rs.getBigDecimal("discount_value"), orders, discount, rs.getBigDecimal("merchandise"),
                    rs.getBigDecimal("net"), rs.getBigDecimal("gross"), average(discount, orders));
            },
            utc(q.start()), utc(q.endExclusive()));
        Long paid = jdbc.queryForObject("""
            select count(*) from commerce_orders where status = 'PAID' and paid_at >= ? and paid_at < ?
            """, Long.class, utc(q.start()), utc(q.endExclusive()));
        long paidOrders = paid == null ? 0 : paid;
        long couponOrders = rows.stream().mapToLong(CouponRow::orders).sum();
        BigDecimal totalDiscount = rows.stream().map(CouponRow::discount).reduce(ZERO_MONEY, BigDecimal::add);
        BigDecimal share = paidOrders == 0 ? ZERO_MONEY
            : BigDecimal.valueOf(couponOrders).multiply(HUNDRED).divide(BigDecimal.valueOf(paidOrders), 2, RoundingMode.HALF_UP);
        return new Coupons(q.meta(), paidOrders, couponOrders, share, totalDiscount, rows);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Returns returns(Query q, String dimension) {
        boolean category = "category".equals(dimension);
        if (!category && !"product".equals(dimension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Boyut product veya category olmalıdır.");
        }
        String select = category
            ? "c.id as key_id, null::text as code, coalesce(c.name, 'Kategorisiz') as label"
            : """
                l.sku_id as key_id,
                (array_agg(l.sku_code order by o.paid_at desc, o.id desc))[1] as code,
                (array_agg(l.product_name order by o.paid_at desc, o.id desc))[1] as label
                """;
        String joins = category ? """
            left join catalog_skus s on s.id = l.sku_id
            left join catalog_product_categories pc on pc.product_id = s.product_id and pc.is_primary
            left join catalog_categories c on c.id = pc.category_id
            """ : "";
        String group = category ? "c.id, c.name" : "l.sku_id";
        List<ReturnRow> all = jdbc.query("""
            select %s, sum(l.quantity) as sold, coalesce(sum(r.qty), 0) as returned
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            %s
            left join lateral (
                select sum(rl.quantity) as qty
                from return_request_lines rl
                join return_requests rq on rq.id = rl.request_id
                where rl.order_id = l.order_id and rl.line_no = l.line_no
                  and rq.status in ('SUBMITTED', 'APPROVED', 'RECEIVED')
            ) r on true
            where o.status = 'PAID' and o.paid_at >= ? and o.paid_at < ?
            group by %s
            """.formatted(select, joins, group),
            (rs, n) -> {
                BigDecimal sold = rs.getBigDecimal("sold");
                BigDecimal returned = rs.getBigDecimal("returned");
                return new ReturnRow(rs.getObject("key_id", Long.class), rs.getString("code"), rs.getString("label"),
                    sold, returned, rate(returned, sold));
            },
            utc(q.start()), utc(q.endExclusive()));
        BigDecimal sold = all.stream().map(ReturnRow::soldQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal returned = all.stream().map(ReturnRow::returnedQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<ReturnRow> rows = all.stream()
            .filter(row -> row.returnedQuantity().signum() > 0)
            .sorted(Comparator.comparing(ReturnRow::returnRatePercent).reversed()
                .thenComparing(Comparator.comparing(ReturnRow::returnedQuantity).reversed())
                .thenComparing(ReturnRow::label, Comparator.nullsLast(Comparator.naturalOrder())))
            .limit(q.top())
            .toList();
        return new Returns(q.meta(), dimension, sold, returned, rate(returned, sold), rows);
    }

    private static DimensionRow withShare(DimensionRow r, BigDecimal total) {
        BigDecimal share = total.signum() == 0 ? ZERO_MONEY
            : r.gross().multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP);
        return new DimensionRow(r.id(), r.code(), r.label(), r.other(), r.quantity(), r.orders(), r.merchandise(),
            r.discount(), r.net(), r.tax(), r.gross(), share);
    }

    private static BigDecimal sum(List<DimensionRow> rows, java.util.function.Function<DimensionRow, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal average(BigDecimal total, long count) {
        return count == 0 ? ZERO_MONEY : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal rate(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? ZERO_MONEY : part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }
}
