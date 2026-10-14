package com.harf29.commerce.anomaly;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Detects stock/price anomalies and records them in the SAME transaction as the catalog change
 * that caused them (ERP sync, ERP reconciliation, admin edit), so a rolled-back change never
 * leaves an anomaly behind and a committed one never loses it.
 *
 * <p>Detection is pure arithmetic on values the caller already holds, so an unchanged SKU costs
 * nothing. Only when a rule fires is there any I/O, and that insert runs in a SAVEPOINT
 * (nested transaction): if it fails, only the savepoint is rolled back, the failure is logged
 * without data, and the surrounding sync or edit carries on. Recording can therefore never abort
 * the change it observes.
 */
@Component
public class CatalogAnomalyRecorder {
    private static final Logger log = LoggerFactory.getLogger(CatalogAnomalyRecorder.class);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public enum Source { ERP_SYNC, ERP_RECONCILE, ADMIN_EDIT }

    /** Values before and after one SKU change. Null "old" values mean the SKU did not exist. */
    public record Change(
        Long skuId,
        String erpSkuId,
        BigDecimal oldPrice,
        BigDecimal newPrice,
        BigDecimal oldStock,
        BigDecimal newStock,
        BigDecimal reportedStock,
        boolean wasActive,
        boolean isActive,
        boolean created
    ) {}

    public record Finding(String type, String severity, BigDecimal oldValue, BigDecimal newValue,
                          BigDecimal changePercent, Map<String, Object> detail) {}

    private final JdbcTemplate jdbc;
    private final CatalogAnomalyProperties props;
    private final TransactionTemplate nested;
    private final ObjectMapper json;

    public CatalogAnomalyRecorder(
        JdbcTemplate jdbc,
        CatalogAnomalyProperties props,
        PlatformTransactionManager transactionManager,
        ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.props = props;
        this.json = json;
        this.nested = new TransactionTemplate(transactionManager);
        this.nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    /** Never throws. */
    public void record(Source source, Long syncRunId, Change change) {
        if (!props.enabled()) return;
        try {
            List<Finding> findings = new ArrayList<>(detect(change));
            if (findings.isEmpty() && !(change.wasActive() && !change.isActive() && !change.created())) return;
            nested.executeWithoutResult(status -> {
                Long skuId = change.skuId() != null ? change.skuId() : resolve(change.erpSkuId());
                if (skuId == null) return;
                List<Finding> all = new ArrayList<>(findings);
                if (change.wasActive() && !change.isActive() && !change.created()) {
                    deactivation(skuId).ifPresent(all::add);
                }
                for (Finding finding : all) insert(source, syncRunId, skuId, finding);
            });
        } catch (RuntimeException failure) {
            log.warn("Catalog anomaly could not be recorded ({}); the catalog change itself is unaffected.",
                failure.getClass().getSimpleName());
        }
    }

    /** Records open-order impact for SKUs deactivated in bulk (full-sync reconciliation). */
    public void recordDeactivated(Source source, Long syncRunId, List<Long> skuIds) {
        for (Long skuId : skuIds) {
            record(source, syncRunId, new Change(skuId, null, null, null, null, null, null, true, false, false));
        }
    }

    // ---- detection (pure) ------------------------------------------------

    public List<Finding> detect(Change c) {
        List<Finding> found = new ArrayList<>();
        stockFindings(c, found);
        priceFindings(c, found);
        return found;
    }

    private void stockFindings(Change c, List<Finding> out) {
        if (c.reportedStock() != null && c.reportedStock().signum() < 0) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("storedAs", "0");
            out.add(new Finding("NEGATIVE_STOCK", "CRITICAL", c.oldStock(), c.reportedStock(), null, detail));
            return;
        }
        BigDecimal oldStock = c.oldStock();
        BigDecimal newStock = c.newStock();
        if (oldStock == null || newStock == null || oldStock.compareTo(newStock) == 0) return;
        if (newStock.compareTo(oldStock) < 0) {
            BigDecimal drop = oldStock.subtract(newStock);
            if (oldStock.signum() > 0) {
                BigDecimal pct = percent(drop, oldStock);
                if (drop.compareTo(props.stockDropMinUnits()) >= 0 && pct.compareTo(props.stockDropPercent()) >= 0) {
                    out.add(new Finding("STOCK_DROP", newStock.signum() == 0 ? "CRITICAL" : "WARNING",
                        oldStock, newStock, pct.negate(), thresholds(props.stockDropPercent(), props.stockDropMinUnits())));
                }
            }
        } else {
            BigDecimal jump = newStock.subtract(oldStock);
            BigDecimal pct = oldStock.signum() > 0 ? percent(jump, oldStock) : null;
            boolean percentOk = pct == null || pct.compareTo(props.stockJumpPercent()) >= 0;
            if (jump.compareTo(props.stockJumpMinUnits()) >= 0 && percentOk) {
                out.add(new Finding("STOCK_JUMP", "WARNING", oldStock, newStock, pct,
                    thresholds(props.stockJumpPercent(), props.stockJumpMinUnits())));
            }
        }
    }

    private void priceFindings(Change c, List<Finding> out) {
        BigDecimal oldPrice = c.oldPrice();
        BigDecimal newPrice = c.newPrice();
        boolean zero = newPrice == null || newPrice.signum() == 0;
        if (c.created()) {
            if (newPrice != null && newPrice.signum() == 0) {
                out.add(new Finding("PRICE_ZERO", "WARNING", null, newPrice, null, Map.of("onCreate", true)));
            }
            return;
        }
        if (oldPrice == null || oldPrice.signum() <= 0) return;
        if (zero) {
            out.add(new Finding("PRICE_ZERO", "CRITICAL", oldPrice, newPrice, new BigDecimal("-100.00"),
                Map.of("priceRemoved", newPrice == null)));
            return;
        }
        if (oldPrice.compareTo(newPrice) == 0) return;
        BigDecimal pct = percent(newPrice.subtract(oldPrice).abs(), oldPrice);
        if (pct.compareTo(props.priceChangePercent()) < 0) return;
        boolean up = newPrice.compareTo(oldPrice) > 0;
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("thresholdPercent", props.priceChangePercent());
        detail.put("criticalPercent", props.priceCriticalPercent());
        out.add(new Finding(up ? "PRICE_INCREASE" : "PRICE_DROP",
            pct.compareTo(props.priceCriticalPercent()) >= 0 ? "CRITICAL" : "WARNING",
            oldPrice, newPrice, up ? pct : pct.negate(), detail));
    }

    // ---- persistence -----------------------------------------------------

    private java.util.Optional<Finding> deactivation(long skuId) {
        Long held = jdbc.queryForObject("""
            select count(*) from inventory_reservations
            where sku_id = ? and status = 'HELD' and expires_at > now()
            """, Long.class, skuId);
        Long paid = jdbc.queryForObject("""
            select count(distinct o.id)
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            where l.sku_id = ? and o.status = 'PAID' and o.fulfilment_status in ('UNFULFILLED', 'PREPARING')
            """, Long.class, skuId);
        long heldReservations = held == null ? 0 : held;
        long unfulfilledPaidOrders = paid == null ? 0 : paid;
        if (heldReservations == 0 && unfulfilledPaidOrders == 0) return java.util.Optional.empty();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("heldReservations", heldReservations);
        detail.put("unfulfilledPaidOrders", unfulfilledPaidOrders);
        return java.util.Optional.of(new Finding("SKU_DEACTIVATED_WITH_OPEN_ORDERS",
            unfulfilledPaidOrders > 0 ? "CRITICAL" : "WARNING", null, null, null, detail));
    }

    private Long resolve(String erpSkuId) {
        if (erpSkuId == null) return null;
        return jdbc.query("select id from catalog_skus where erp_sku_id = ?",
            (rs, n) -> rs.getLong(1), erpSkuId).stream().findFirst().orElse(null);
    }

    private void insert(Source source, Long syncRunId, long skuId, Finding f) {
        jdbc.update("""
            insert into catalog_anomalies(
                anomaly_type, severity, source, sku_id, product_id, sku_code, product_name,
                old_value, new_value, change_percent, detail, sync_run_id
            )
            select ?, ?, ?, s.id, p.id, s.sku_code, p.name, ?, ?, ?, ?::jsonb, ?
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            where s.id = ?
            """,
            f.type(), f.severity(), source.name(), f.oldValue(), f.newValue(), f.changePercent(),
            json.writeValueAsString(f.detail() == null ? Map.of() : f.detail()), syncRunId, skuId);
    }

    private static Map<String, Object> thresholds(BigDecimal percent, BigDecimal units) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("thresholdPercent", percent);
        detail.put("thresholdUnits", units);
        return detail;
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }
}
