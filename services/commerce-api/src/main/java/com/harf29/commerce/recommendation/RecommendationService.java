package com.harf29.commerce.recommendation;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import com.harf29.commerce.catalog.PublicCatalogRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * "Bunu alanlar bunları da aldı". Pairs are computed from real PAID order lines by {@link #recompute} (scheduled job,
 * default off, or the admin button) into {@code catalog_copurchase_pairs}; the public API only reads that table.
 *
 * <p>Privacy (k-anonymity): a pair is written only when it was bought together in at least k distinct orders AND by at
 * least k distinct customer accounts, k = max(3, configured). The table holds product ids and counts only, so one
 * customer's basket can never be reconstructed from what the shelf shows.
 *
 * <p>Ranking: within the k-anonymous pairs, A->B is ordered by {@code score = confidence * lift} where
 * {@code confidence = orders(A and B) / orders(A)} and {@code lift = orders(A and B) * N / (orders(A) * orders(B))},
 * N being the multi-product orders considered. Lift removes the best-seller advantage (a product in every basket has
 * lift near 1); confidence keeps lift from rewarding tiny coincidences. Pairs below {@code min-confidence} are dropped.
 * Ranking never lowers the k floor: it only reorders pairs that already passed it.
 *
 * <p>Honesty: orders that are not PAID or are cancelled are ignored, a product whose every line of an order was fully
 * refunded does not count for that order, and nothing is invented to fill the shelf.
 */
@Service
public class RecommendationService {
    public static final int SHELF_SIZE = 8;
    private static final long LOCK_KEY = 4_723_001L;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RecommendationProperties properties;
    private final StaffAuditRepository audit;
    private final PublicCatalogRepository catalog;

    public RecommendationService(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                 RecommendationProperties properties, StaffAuditRepository audit,
                                 PublicCatalogRepository catalog) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.properties = properties;
        this.audit = audit;
        this.catalog = catalog;
    }

    // ---------------------------------------------------------------- computation

    /** Quantity of the order line already covered by refunds that did not fail (alias {@code ol}). */
    private static final String REFUNDED_QTY = """
        coalesce((select sum(prl.quantity) from payment_refund_lines prl
                  join payment_refunds pr on pr.id = prl.refund_id
                  where prl.order_id = ol.order_id and prl.line_no = ol.line_no
                    and (pr.status <> 'FAILED' or pr.needs_attention)), 0)
        """;

    /**
     * Rebuilds the whole table. Idempotent: the same orders always produce the same rows. One run at a time
     * (advisory lock); a concurrent call answers 409. The outcome is always recorded in {@code catalog_copurchase_runs}.
     */
    public RunSummary recompute(Long staffId, String trigger) {
        Instant started = Instant.now();
        int k = properties.getMinSupport();
        int window = properties.getWindowDays();
        try {
            int[] counts = tx.execute(status -> {
                Boolean locked = jdbc.queryForObject("select pg_try_advisory_xact_lock(?)", Boolean.class, LOCK_KEY);
                if (!Boolean.TRUE.equals(locked)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Hesaplama zaten çalışıyor.");
                }
                jdbc.execute("set local statement_timeout = 300000");
                jdbc.update("""
                    create temporary table tmp_copurchase_op on commit drop as
                    with live as (
                        select ol.order_id, s.product_id, o.account_id,
                               ol.quantity > %s as has_remaining
                        from commerce_order_lines ol
                        join commerce_orders o on o.id = ol.order_id
                        join catalog_skus s on s.id = ol.sku_id
                        where o.status = 'PAID' and o.fulfilment_status <> 'CANCELLED'
                          and o.paid_at >= now() - make_interval(days => ?)
                    ), op as (
                        select order_id, product_id, account_id from live
                        group by order_id, product_id, account_id
                        having bool_or(has_remaining)
                    ), sized as (
                        select order_id from op group by order_id having count(*) between 2 and ?
                    )
                    select op.order_id, op.product_id, op.account_id from op join sized using (order_id)
                    """.formatted(REFUNDED_QTY), window, properties.getMaxOrderProducts());
                Integer orders = jdbc.queryForObject("select count(distinct order_id) from tmp_copurchase_op", Integer.class);
                jdbc.update("delete from catalog_copurchase_pairs");
                int written = jdbc.update("""
                    insert into catalog_copurchase_pairs(product_id, related_product_id, support_orders, support_accounts,
                                                         confidence, lift, score, computed_at)
                    select product_id, related_product_id, support_orders, support_accounts,
                           confidence, lift, score, now()
                    from (
                        select scored.*,
                               row_number() over (partition by product_id
                                   order by score desc, support_orders desc, support_accounts desc, related_product_id) as rn
                        from (
                            select pr.product_id, pr.related_product_id, pr.support_orders, pr.support_accounts,
                                   round(pr.support_orders::numeric / ca.n, 6) as confidence,
                                   round(pr.support_orders::numeric * tot.n / (ca.n::numeric * cb.n), 6) as lift,
                                   round((pr.support_orders::numeric / ca.n)
                                         * (pr.support_orders::numeric * tot.n / (ca.n::numeric * cb.n)), 6) as score
                            from (
                                select a.product_id, b.product_id as related_product_id,
                                       count(*) as support_orders, count(distinct a.account_id) as support_accounts
                                from tmp_copurchase_op a
                                join tmp_copurchase_op b on b.order_id = a.order_id and b.product_id <> a.product_id
                                group by a.product_id, b.product_id
                                having count(*) >= ? and count(distinct a.account_id) >= ?
                            ) pr
                            join (select product_id, count(distinct order_id) as n from tmp_copurchase_op group by product_id) ca
                                on ca.product_id = pr.product_id
                            join (select product_id, count(distinct order_id) as n from tmp_copurchase_op group by product_id) cb
                                on cb.product_id = pr.related_product_id
                            cross join (select count(distinct order_id) as n from tmp_copurchase_op) tot
                        ) scored
                        where confidence >= ?
                    ) ranked
                    where rn <= ?
                    """, k, k, properties.getMinConfidence(), properties.getPerProductLimit());
                return new int[] {orders == null ? 0 : orders, written};
            });
            return recordRun(trigger, staffId, "SUCCEEDED", started, k, window, counts[0], counts[1], null);
        } catch (ResponseStatusException conflict) {
            throw conflict;
        } catch (RuntimeException failure) {
            recordRun(trigger, staffId, "FAILED", started, k, window, 0, 0, failure.getClass().getSimpleName());
            throw failure;
        }
    }

    private RunSummary recordRun(String trigger, Long staffId, String status, Instant started, int k, int window,
                                 int orders, int pairs, String errorClass) {
        Instant finished = Instant.now();
        Long id = jdbc.queryForObject("""
            insert into catalog_copurchase_runs(trigger_kind, status, started_by, started_at, finished_at,
                min_support, window_days, orders_considered, pairs_written, error_class)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
            """, Long.class, trigger, status, staffId, java.sql.Timestamp.from(started), java.sql.Timestamp.from(finished),
            k, window, orders, pairs, errorClass);
        if ("MANUAL".equals(trigger)) {
            audit.record(staffId, "RECOMMENDATION_RECOMPUTE", "CATALOG_COPURCHASE", String.valueOf(id),
                Map.of("status", status, "ordersConsidered", orders, "pairsWritten", pairs, "minSupport", k));
        }
        return new RunSummary(id, trigger, status, started, finished, k, window, orders, pairs, errorClass);
    }

    // ---------------------------------------------------------------- admin

    @Transactional(readOnly = true)
    public Overview overview() {
        Boolean enabled = jdbc.queryForObject("select shelf_enabled from catalog_copurchase_settings where id = 1", Boolean.class);
        List<RunSummary> runs = jdbc.query("""
            select id, trigger_kind, status, started_at, finished_at, min_support, window_days,
                   orders_considered, pairs_written, error_class
            from catalog_copurchase_runs order by started_at desc, id desc limit 1
            """, (rs, n) -> new RunSummary(rs.getLong("id"), rs.getString("trigger_kind"), rs.getString("status"),
                rs.getTimestamp("started_at").toInstant(), rs.getTimestamp("finished_at").toInstant(),
                rs.getInt("min_support"), rs.getInt("window_days"), rs.getInt("orders_considered"),
                rs.getInt("pairs_written"), rs.getString("error_class")));
        Integer pairs = jdbc.queryForObject("select count(*) from catalog_copurchase_pairs", Integer.class);
        Integer hidden = jdbc.queryForObject("select count(*) from catalog_copurchase_hidden_pairs", Integer.class);
        return new Overview(Boolean.TRUE.equals(enabled), properties.isJobEnabled(), properties.getMinSupport(),
            properties.getWindowDays(), pairs == null ? 0 : pairs, hidden == null ? 0 : hidden,
            runs.isEmpty() ? null : runs.get(0));
    }

    @Transactional
    public Overview setShelfEnabled(long staffId, boolean enabled) {
        Boolean before = jdbc.queryForObject(
            "select shelf_enabled from catalog_copurchase_settings where id = 1 for update", Boolean.class);
        if (Boolean.valueOf(enabled).equals(before)) return overview();
        jdbc.update("update catalog_copurchase_settings set shelf_enabled = ?, updated_by = ?, updated_at = now() where id = 1",
            enabled, staffId);
        audit.record(staffId, enabled ? "RECOMMENDATION_SHELF_ENABLE" : "RECOMMENDATION_SHELF_DISABLE",
            "CATALOG_COPURCHASE", "shelf", Map.of("shelfEnabled", enabled));
        return overview();
    }

    @Transactional(readOnly = true)
    public List<AdminPair> pairs(String query, int limit) {
        String like = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase(java.util.Locale.ROOT)
            .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query("""
            select c.product_id, p.slug as slug, p.name as name, c.related_product_id, r.slug as related_slug,
                   r.name as related_name, c.support_orders, c.support_accounts,
                   exists (select 1 from catalog_copurchase_hidden_pairs h
                           where h.low_product_id = least(c.product_id, c.related_product_id)
                             and h.high_product_id = greatest(c.product_id, c.related_product_id)) as hidden
            from catalog_copurchase_pairs c
            join catalog_products p on p.id = c.product_id
            join catalog_products r on r.id = c.related_product_id
            where (c.product_id < c.related_product_id
                   or not exists (select 1 from catalog_copurchase_pairs x
                                  where x.product_id = c.related_product_id and x.related_product_id = c.product_id))
              and (?::text is null or lower(p.slug) like ? escape '\\' or lower(p.name) like ? escape '\\'
                   or lower(r.slug) like ? escape '\\' or lower(r.name) like ? escape '\\')
            order by c.support_orders desc, c.product_id, c.related_product_id
            limit ?
            """, (rs, n) -> new AdminPair(rs.getLong("product_id"), rs.getString("slug"), rs.getString("name"),
                rs.getLong("related_product_id"), rs.getString("related_slug"), rs.getString("related_name"),
                rs.getInt("support_orders"), rs.getInt("support_accounts"), rs.getBoolean("hidden")),
            like, like, like, like, like, Math.max(1, Math.min(limit, 200)));
    }

    @Transactional
    public void setPairHidden(long staffId, long a, long b, boolean hidden) {
        if (a == b) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ürün kendisiyle eşleştirilemez.");
        long low = Math.min(a, b);
        long high = Math.max(a, b);
        List<String> slugs = jdbc.queryForList(
            "select slug from catalog_products where id in (?, ?) order by id", String.class, low, high);
        if (slugs.size() != 2) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
        int changed = hidden
            ? jdbc.update("""
                insert into catalog_copurchase_hidden_pairs(low_product_id, high_product_id, hidden_by)
                values (?, ?, ?) on conflict do nothing
                """, low, high, staffId)
            : jdbc.update("delete from catalog_copurchase_hidden_pairs where low_product_id = ? and high_product_id = ?", low, high);
        if (changed == 0) return;
        audit.record(staffId, hidden ? "RECOMMENDATION_PAIR_HIDE" : "RECOMMENDATION_PAIR_UNHIDE",
            "CATALOG_COPURCHASE_PAIR", low + ":" + high, Map.of("lowSlug", slugs.get(0), "highSlug", slugs.get(1)));
    }

    // ---------------------------------------------------------------- public shelf

    /**
     * Related products for the product page, best support first. Visibility is evaluated now, not at computation time:
     * published, active, priced and in stock; hidden pairs, curated complementary links and the product itself are
     * left out. The hard {@code >= 3} floor is repeated here as defence in depth. Support counts are never returned.
     */
    @Transactional(readOnly = true)
    public List<PublicCatalogProductSummary> shelf(String slug) {
        Boolean enabled = jdbc.queryForObject("select shelf_enabled from catalog_copurchase_settings where id = 1", Boolean.class);
        if (!Boolean.TRUE.equals(enabled)) return List.of();
        List<String> slugs = jdbc.queryForList("""
            select r.slug
            from catalog_products p
            join catalog_copurchase_pairs c on c.product_id = p.id
            join catalog_products r on r.id = c.related_product_id
            where p.slug = ?
              and p.is_active and p.publication_status = 'PUBLISHED' and p.published_at <= now()
              and r.is_active and r.publication_status = 'PUBLISHED' and r.published_at <= now()
              and c.support_orders >= ? and c.support_accounts >= ?
              and exists (select 1 from catalog_skus s
                          where s.product_id = r.id and s.is_active and s.public_price is not null and s.stock_quantity > 0)
              and not exists (select 1 from catalog_copurchase_hidden_pairs h
                              where h.low_product_id = least(p.id, r.id) and h.high_product_id = greatest(p.id, r.id))
              and not exists (select 1 from catalog_product_links k
                              where k.product_id = p.id and k.linked_product_id = r.id)
            order by c.score desc, c.support_orders desc, c.support_accounts desc, r.id
            limit ?
            """, String.class, slug, RecommendationProperties.MIN_SUPPORT_FLOOR,
            RecommendationProperties.MIN_SUPPORT_FLOOR, SHELF_SIZE);
        return catalog.productsBySlugs(slugs);
    }

    public record RunSummary(
        long id, String trigger, String status, Instant startedAt, Instant finishedAt,
        int minSupport, int windowDays, int ordersConsidered, int pairsWritten, String errorClass
    ) {}

    public record Overview(
        boolean shelfEnabled, boolean jobEnabled, int minSupport, int windowDays,
        int pairCount, int hiddenPairCount, RunSummary lastRun
    ) {}

    public record AdminPair(
        long productId, String slug, String name, long relatedProductId, String relatedSlug, String relatedName,
        int supportOrders, int supportAccounts, boolean hidden
    ) {}
}
