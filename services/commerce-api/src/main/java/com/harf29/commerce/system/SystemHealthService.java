package com.harf29.commerce.system;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Aggregates queue/outbox health straight from the operational tables. Contains no personal
 * data: only counts, ages, ids and a truncated technical error for DEAD rows.
 */
@Service
public class SystemHealthService {
    public enum Level { ok, warning, critical }

    public record Check(
        String key, String title, Level status, Map<String, Long> metrics, String message, String href
    ) {}

    public record DeadItem(String kind, long id, String label, int attempts, String lastError, OffsetDateTime at) {}

    public record Report(Level overall, OffsetDateTime computedAt, List<Check> checks, List<DeadItem> deadItems) {}

    public record RequeueResult(boolean requeued, String status) {}

    private record Cached(long atMillis, Report report) {}

    private final JdbcTemplate jdbc;
    private final SystemHealthProperties props;
    private final StaffAuditRepository audit;
    private final boolean syncWorkerEnabled;
    private final com.harf29.commerce.orderexport.OrderExportGateway orderExportGateway;
    private final com.harf29.commerce.carrier.CarrierGateway carrierGateway;
    private final com.harf29.commerce.approval.ApprovalProperties approvalProperties;
    private final com.harf29.commerce.invoicing.InvoiceGateway invoiceGateway;
    private final AtomicReference<Cached> cache = new AtomicReference<>();

    public SystemHealthService(
        JdbcTemplate jdbc,
        SystemHealthProperties props,
        StaffAuditRepository audit,
        @Value("${catalog.sync.worker.enabled:false}") boolean syncWorkerEnabled,
        com.harf29.commerce.orderexport.OrderExportGateway orderExportGateway,
        com.harf29.commerce.carrier.CarrierGateway carrierGateway,
        com.harf29.commerce.approval.ApprovalProperties approvalProperties,
        com.harf29.commerce.invoicing.InvoiceGateway invoiceGateway
    ) {
        this.approvalProperties = approvalProperties;
        this.invoiceGateway = invoiceGateway;
        this.orderExportGateway = orderExportGateway;
        this.carrierGateway = carrierGateway;
        this.jdbc = jdbc;
        this.props = props;
        this.audit = audit;
        this.syncWorkerEnabled = syncWorkerEnabled;
    }

    /** Short-lived cache so Prometheus scrapes (many gauges) cost one query round. */
    public Report cached() {
        Cached current = cache.get();
        long now = System.currentTimeMillis();
        if (current != null && now - current.atMillis < props.cacheSeconds() * 1000) return current.report;
        Report fresh = report();
        cache.set(new Cached(now, fresh));
        return fresh;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Report report() {
        List<Check> checks = List.of(
            queueCheck("durable_jobs", "Kalıcı işler", "durable_jobs", "status in ('READY')", "available_at",
                "status = 'DEAD'", "status = 'RUNNING'", "/sistem-durumu"),
            catalogSync(),
            queueCheck("search_outbox", "Arama indeks kuyruğu", "search_index_outbox", "status = 'READY'", "available_at",
                "status = 'DEAD'", "status = 'RUNNING'", "/sistem-durumu"),
            notificationOutbox(),
            stockAlerts(),
            priceAlerts(),
            reservationExpiry(),
            paymentReconciliation(),
            orderExport(),
            carrierShipments(),
            catalogAnomalies(),
            refunds(),
            approvals(),
            invoiceDocuments()
        );
        Level overall = checks.stream().map(Check::status).max(Enum::compareTo).orElse(Level.ok);
        return new Report(overall, OffsetDateTime.now(), checks, deadItems());
    }

    // ---- checks ----------------------------------------------------------

    private Check queueCheck(
        String key, String title, String table, String readyWhere, String availableColumn,
        String deadWhere, String runningWhere, String href
    ) {
        Map<String, Object> row = jdbc.queryForMap("select"
            + " count(*) filter (where " + readyWhere + ") as ready,"
            + " count(*) filter (where " + runningWhere + ") as running,"
            + " count(*) filter (where " + deadWhere + ") as dead,"
            + " coalesce(floor(extract(epoch from now() - min(" + availableColumn + ")"
            + "   filter (where (" + readyWhere + ") and " + availableColumn + " <= now()))), 0) as oldest"
            + " from " + table);
        Map<String, Long> metrics = metrics(row, "ready", "running", "dead", "oldest");
        Level level = worst(
            byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()),
            byCount(metrics.get("ready"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check(key, title, level, metrics, queueMessage(metrics), href);
    }

    private Check notificationOutbox() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status = 'PENDING') as pending,
                   count(*) filter (where status = 'RETRY') as retry,
                   count(*) filter (where status = 'DEAD') as dead,
                   count(*) filter (where status = 'UNKNOWN_DELIVERY') as unknown,
                   coalesce(floor(extract(epoch from now() - min(available_at)
                     filter (where status in ('PENDING','RETRY') and available_at <= now()))), 0) as oldest
            from notification_outbox
            """);
        Map<String, Long> metrics = metrics(row, "pending", "retry", "dead", "unknown", "oldest");
        long backlog = metrics.get("pending") + metrics.get("retry");
        Level level = worst(
            byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()),
            // Delivery outcome unknown: an operator must decide, so it counts like a failed item.
            byCount(metrics.get("unknown"), props.deadWarning(), props.deadCritical()),
            byCount(backlog, props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("notification_outbox", "E-posta bildirim kuyruğu", level, metrics,
            metrics.get("pending") + " bekleyen, " + metrics.get("retry") + " yeniden denenecek, "
                + metrics.get("dead") + " başarısız (DEAD), " + metrics.get("unknown")
                + " teslimatı belirsiz (elle karar gerekir).", "/bildirimler");
    }

    private Check stockAlerts() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where processed_at is null) as ready,
                   count(*) filter (where outcome = 'DEAD') as dead,
                   coalesce(floor(extract(epoch from now() - min(available_at)
                     filter (where processed_at is null and available_at <= now()))), 0) as oldest
            from stock_alert_events
            """);
        Map<String, Long> metrics = metrics(row, "ready", "dead", "oldest");
        Level level = worst(
            byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()),
            byCount(metrics.get("ready"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("stock_alert_events", "Stok habercisi olayları", level, metrics,
            metrics.get("ready") + " bekleyen, " + metrics.get("dead") + " başarısız (DEAD).", "/sistem-durumu");
    }

    private Check priceAlerts() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where processed_at is null) as ready,
                   count(*) filter (where outcome = 'DEAD') as dead,
                   coalesce(floor(extract(epoch from now() - min(available_at)
                     filter (where processed_at is null and available_at <= now()))), 0) as oldest
            from price_alert_events
            """);
        Map<String, Long> metrics = metrics(row, "ready", "dead", "oldest");
        Level level = worst(
            byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()),
            byCount(metrics.get("ready"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("price_alert_events", "Fiyat alarmı olayları", level, metrics,
            metrics.get("ready") + " bekleyen, " + metrics.get("dead") + " başarısız (DEAD).", "/sistem-durumu");
    }

    private Check reservationExpiry() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) as overdue,
                   coalesce(floor(extract(epoch from now() - min(reservation_expires_at))), 0) as oldest
            from commerce_orders
            where status = 'AWAITING_PAYMENT'
              and reservation_expires_at < now() - (? * interval '1 second')
            """, props.reservationGraceSeconds());
        Map<String, Long> metrics = metrics(row, "overdue", "oldest");
        Level level = worst(
            byCount(metrics.get("overdue"), 1, props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("reservation_expiry", "Süresi geçen rezervasyonlar", level, metrics,
            metrics.get("overdue") + " ödeme bekleyen sipariş süresini aştı (süre dolum işçisi çalışmalı).", "/siparisler");
    }

    private Check paymentReconciliation() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status in ('PENDING','PROCESSING','RETRY')) as open,
                   count(*) filter (where status = 'DEAD') as dead,
                   coalesce(floor(extract(epoch from now() - min(next_attempt_at)
                     filter (where status in ('PENDING','RETRY') and next_attempt_at <= now()))), 0) as oldest
            from payment_reconciliation_jobs
            """);
        Map<String, Long> metrics = metrics(row, "open", "dead", "oldest");
        Level level = worst(
            byCount(metrics.get("dead"), 1, props.paymentDeadCritical()),
            byCount(metrics.get("open"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("payment_reconciliation", "Ödeme uzlaştırma", level, metrics,
            metrics.get("open") + " açık, " + metrics.get("dead") + " başarısız (DEAD) uzlaştırma işi.", "/odeme-uzlastirma");
    }

    private Check orderExport() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status in ('PENDING','FAILED')) as pending,
                   count(*) filter (where status = 'IN_PROGRESS') as running,
                   count(*) filter (where status = 'DEAD') as dead,
                   coalesce(floor(extract(epoch from now() - min(next_attempt_at)
                     filter (where status in ('PENDING','FAILED') and next_attempt_at <= now()))), 0) as oldest
            from order_export_jobs
            """);
        Map<String, Long> metrics = metrics(row, "pending", "running", "dead", "oldest");
        boolean connected = orderExportGateway.enabled();
        metrics.put("connected", connected ? 1L : 0L); // 0 = provider disabled: queued rows legitimately wait
        Level backlog = worst(
            byCount(metrics.get("pending"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        // Without an ERP connection every paid order legitimately waits; that must not page as critical.
        if (!connected && backlog.compareTo(Level.warning) > 0) backlog = Level.warning;
        Level level = worst(byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()), backlog);
        String message = metrics.get("pending") + " bekleyen, " + metrics.get("running") + " çalışıyor, "
            + metrics.get("dead") + " başarısız (DEAD) sipariş aktarımı"
            + (connected ? "." : "; ERP bağlantısı yapılandırılmadı.");
        return new Check("order_export", "ERP sipariş aktarımı", level, metrics, message, "/erp-aktarim");
    }

    private Check invoiceDocuments() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status in ('PENDING','FAILED')) as pending,
                   count(*) filter (where status = 'IN_PROGRESS') as running,
                   count(*) filter (where status in ('DEAD','REJECTED')) as dead,
                   coalesce(floor(extract(epoch from now() - min(next_attempt_at)
                     filter (where status in ('PENDING','FAILED') and next_attempt_at <= now()))), 0) as oldest
            from invoice_documents
            """);
        Map<String, Long> metrics = metrics(row, "pending", "running", "dead", "oldest");
        boolean connected = invoiceGateway.enabled();
        metrics.put("connected", connected ? 1L : 0L); // 0 = provider disabled: queued rows legitimately wait
        Level backlog = worst(
            byCount(metrics.get("pending"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        // Without a provider every queued document legitimately waits; that must not page as critical.
        if (!connected && backlog.compareTo(Level.warning) > 0) backlog = Level.warning;
        Level level = worst(byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()), backlog);
        String message = metrics.get("pending") + " bekleyen, " + metrics.get("running") + " çalışıyor, "
            + metrics.get("dead") + " reddedilen/başarısız (DEAD) fatura belgesi"
            + (connected ? "." : "; fatura sağlayıcısı yapılandırılmadı.");
        return new Check("invoice_documents", "Fatura belgeleri", level, metrics, message, "/faturalar");
    }

    /** Carrier shipment creation queue. With no carrier configured there is nothing to do and the check stays green. */
    private Check carrierShipments() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status in ('PENDING','FAILED')) as pending,
                   count(*) filter (where status in ('IN_PROGRESS','CANCEL_REQUESTED')) as running,
                   count(*) filter (where status = 'DEAD') as dead,
                   coalesce(floor(extract(epoch from now() - min(next_attempt_at)
                     filter (where status in ('PENDING','FAILED') and next_attempt_at <= now()))), 0) as oldest
            from carrier_shipments
            """);
        Map<String, Long> metrics = metrics(row, "pending", "running", "dead", "oldest");
        boolean connected = carrierGateway.enabled();
        metrics.put("connected", connected ? 1L : 0L); // 0 = provider disabled: queued rows legitimately wait
        Level level = worst(
            byCount(metrics.get("dead"), props.deadWarning(), props.deadCritical()),
            byCount(metrics.get("pending"), props.backlogWarning(), props.backlogCritical()),
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        String message = metrics.get("pending") + " bekleyen, " + metrics.get("running") + " çalışıyor, "
            + metrics.get("dead") + " başarısız (DEAD) kargo kaydı"
            + (connected ? "." : "; kargo entegrasyonu kapalı, kargo bilgisi elle girilir.");
        return new Check("carrier_shipments", "Kargo sevkiyatları", level, metrics, message, "/depo");
    }

    /** Unreviewed CRITICAL stock/price anomalies; WARNING-level ones are listed but never page. */
    private Check catalogAnomalies() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where severity = 'CRITICAL') as critical,
                   count(*) filter (where severity = 'WARNING') as warning,
                   coalesce(floor(extract(epoch from now() - min(created_at)
                     filter (where severity = 'CRITICAL'))), 0) as oldest
            from catalog_anomalies
            where reviewed_at is null
            """);
        Map<String, Long> metrics = metrics(row, "critical", "warning", "oldest");
        Level level = byCount(metrics.get("critical"), props.deadWarning(), props.deadCritical());
        return new Check("catalog_anomalies", "Stok ve fiyat uyarıları", level, metrics,
            metrics.get("critical") + " incelenmemiş kritik, " + metrics.get("warning") + " incelenmemiş uyarı.",
            "/veri-uyarilari");
    }

    private Check refunds() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status in ('REQUESTED','SUBMITTED') and not needs_attention) as open,
                   count(*) filter (where needs_attention) as attention,
                   coalesce(floor(extract(epoch from now() - min(created_at)
                     filter (where status in ('REQUESTED','SUBMITTED') and created_at <= now() - interval '5 minutes'))), 0) as oldest
            from payment_refunds
            """);
        Map<String, Long> metrics = metrics(row, "open", "attention", "oldest");
        Level level = worst(
            metrics.get("attention") > 0 ? Level.critical : Level.ok,
            byCount(metrics.get("oldest"), props.ageWarningSeconds(), props.ageCriticalSeconds())
        );
        return new Check("refunds", "İade ödemeleri", level, metrics,
            metrics.get("open") + " işlemde, " + metrics.get("attention") + " elle inceleme bekliyor.", "/iadeler");
    }

    private Check approvals() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) filter (where status = 'PENDING' and expires_at > now()) as pending,
                   count(*) filter (where status = 'PENDING' and expires_at > now()
                                      and requested_at < now() - (? * interval '1 hour')) as stale,
                   coalesce(floor(extract(epoch from now() - min(requested_at)
                     filter (where status = 'PENDING' and expires_at > now()))), 0) as oldest
            from approval_requests
            """, approvalProperties.getStaleWarningHours());
        Map<String, Long> metrics = metrics(row, "pending", "stale", "oldest");
        Level level = metrics.get("stale") > 0 ? Level.warning : Level.ok;
        return new Check("approvals", "Onay bekleyenler", level, metrics,
            metrics.get("pending") + " onay bekliyor, " + metrics.get("stale") + " tanesi "
                + approvalProperties.getStaleWarningHours() + " saatten uzun süredir bekliyor.", "/onaylar");
    }

    private Check catalogSync() {
        Map<String, Object> row = jdbc.queryForMap("""
            select count(*) as runs,
                   count(*) filter (where status = 'FAILED' and started_at > now() - interval '24 hours') as failed24h,
                   count(*) filter (where status = 'RUNNING' and started_at < now() - interval '1 hour') as stuck,
                   coalesce(floor(extract(epoch from now() - max(finished_at) filter (where status = 'SUCCEEDED'))), -1) as since_success
            from catalog_sync_runs
            """);
        Map<String, Long> metrics = metrics(row, "runs", "failed24h", "stuck", "since_success");
        long since = metrics.get("since_success");
        Level level = worst(
            byCount(metrics.get("failed24h"), props.syncFailedWarning(), props.syncFailedCritical()),
            metrics.get("stuck") > 0 ? Level.warning : Level.ok,
            syncWorkerEnabled && metrics.get("runs") > 0 && since >= 0
                ? byCount(since, props.syncStaleWarningHours() * 3600, props.syncStaleCriticalHours() * 3600)
                : Level.ok,
            syncWorkerEnabled && metrics.get("runs") > 0 && since < 0 ? Level.warning : Level.ok
        );
        String message = metrics.get("runs") == 0
            ? (syncWorkerEnabled ? "Henüz senkronizasyon çalışması yok." : "Senkronizasyon işçisi kapalı; çalışma kaydı yok.")
            : (since < 0 ? "Başarılı senkronizasyon yok" : "Son başarılı senkronizasyon " + (since / 60) + " dk önce")
                + "; son 24 saatte " + metrics.get("failed24h") + " başarısız çalışma.";
        return new Check("catalog_sync", "Katalog senkronizasyonu", level, metrics, message, "/urunler");
    }

    private List<DeadItem> deadItems() {
        List<DeadItem> items = new java.util.ArrayList<>();
        items.addAll(jdbc.query("""
            select id, job_type, attempts, last_error, updated_at from durable_jobs
            where status = 'DEAD' order by updated_at desc, id desc limit 10
            """, (rs, n) -> new DeadItem("durable-jobs", rs.getLong("id"), rs.getString("job_type"),
                rs.getInt("attempts"), trim(rs.getString("last_error")), rs.getObject("updated_at", OffsetDateTime.class))));
        items.addAll(jdbc.query("""
            select id, product_id, attempts, last_error, updated_at from search_index_outbox
            where status = 'DEAD' order by updated_at desc, id desc limit 10
            """, (rs, n) -> new DeadItem("search-outbox", rs.getLong("id"), "ürün #" + rs.getLong("product_id"),
                rs.getInt("attempts"), trim(rs.getString("last_error")), rs.getObject("updated_at", OffsetDateTime.class))));
        items.addAll(jdbc.query("""
            select id, sku_id, attempts, last_error, processed_at from stock_alert_events
            where outcome = 'DEAD' order by processed_at desc, id desc limit 10
            """, (rs, n) -> new DeadItem("stock-alert-events", rs.getLong("id"), "SKU #" + rs.getLong("sku_id"),
                rs.getInt("attempts"), trim(rs.getString("last_error")), rs.getObject("processed_at", OffsetDateTime.class))));
        items.addAll(jdbc.query("""
            select id, sku_id, attempts, last_error, processed_at from price_alert_events
            where outcome = 'DEAD' order by processed_at desc, id desc limit 10
            """, (rs, n) -> new DeadItem("price-alert-events", rs.getLong("id"), "SKU #" + rs.getLong("sku_id"),
                rs.getInt("attempts"), trim(rs.getString("last_error")), rs.getObject("processed_at", OffsetDateTime.class))));
        return List.copyOf(items);
    }

    // ---- actions ---------------------------------------------------------

    /**
     * Moves one DEAD row back to the queue. Idempotent: an already re-queued/active row is
     * reported with requeued=false and no audit entry; only a real transition is audited.
     */
    @Transactional
    public RequeueResult requeue(long staffId, String kind, long id) {
        return switch (kind) {
            case "durable-jobs" -> requeueQueue(staffId, "durable_jobs", "durable_job", "system.durable_job.requeue", id);
            case "search-outbox" -> requeueQueue(staffId, "search_index_outbox", "search_outbox_event", "system.search_outbox.requeue", id);
            case "stock-alert-events" -> requeueStockAlert(staffId, id);
            case "price-alert-events" -> requeuePriceAlert(staffId, id);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bilinmeyen kuyruk türü.");
        };
    }

    private RequeueResult requeueQueue(long staffId, String table, String targetType, String action, long id) {
        List<Map<String, Object>> current = jdbc.queryForList(
            "select status, attempts from " + table + " where id = ? for update", id);
        if (current.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kayıt bulunamadı.");
        String status = (String) current.getFirst().get("status");
        if (!"DEAD".equals(status)) return new RequeueResult(false, status);
        try {
            jdbc.update("update " + table + """
                 set status = 'READY', attempts = 0, available_at = now(), locked_at = null, locked_by = null,
                     last_error = null, finished_at = null, updated_at = now()
                where id = ? and status = 'DEAD'
                """, id);
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aynı iş için zaten etkin bir kayıt var; bu kayıt yeniden kuyruğa alınmadı.");
        }
        audit.record(staffId, action, targetType, Long.toString(id),
            Map.of("previousAttempts", ((Number) current.getFirst().get("attempts")).intValue()));
        return new RequeueResult(true, "READY");
    }

    private RequeueResult requeueStockAlert(long staffId, long id) {
        List<Map<String, Object>> current = jdbc.queryForList(
            "select outcome, attempts from stock_alert_events where id = ? for update", id);
        if (current.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kayıt bulunamadı.");
        String outcome = (String) current.getFirst().get("outcome");
        if (!"DEAD".equals(outcome)) return new RequeueResult(false, outcome == null ? "PENDING" : outcome);
        try {
            jdbc.update("""
                update stock_alert_events
                   set processed_at = null, outcome = null, attempts = 0, available_at = now(), last_error = null
                 where id = ? and outcome = 'DEAD'
                """, id);
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu SKU için bekleyen bir olay zaten var; bu kayıt yeniden kuyruğa alınmadı.");
        }
        audit.record(staffId, "system.stock_alert_event.requeue", "stock_alert_event", Long.toString(id),
            Map.of("previousAttempts", ((Number) current.getFirst().get("attempts")).intValue()));
        return new RequeueResult(true, "PENDING");
    }

    private RequeueResult requeuePriceAlert(long staffId, long id) {
        List<Map<String, Object>> current = jdbc.queryForList(
            "select outcome, attempts from price_alert_events where id = ? for update", id);
        if (current.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kayıt bulunamadı.");
        String outcome = (String) current.getFirst().get("outcome");
        if (!"DEAD".equals(outcome)) return new RequeueResult(false, outcome == null ? "PENDING" : outcome);
        try {
            jdbc.update("""
                update price_alert_events
                   set processed_at = null, outcome = null, attempts = 0, available_at = now(), last_error = null
                 where id = ? and outcome = 'DEAD'
                """, id);
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu SKU için bekleyen bir olay zaten var; bu kayıt yeniden kuyruğa alınmadı.");
        }
        audit.record(staffId, "system.price_alert_event.requeue", "price_alert_event", Long.toString(id),
            Map.of("previousAttempts", ((Number) current.getFirst().get("attempts")).intValue()));
        return new RequeueResult(true, "PENDING");
    }

    // ---- helpers ---------------------------------------------------------

    static Level byCount(long value, long warning, long critical) {
        if (value >= critical) return Level.critical;
        if (value >= warning) return Level.warning;
        return Level.ok;
    }

    static Level worst(Level... levels) {
        Level result = Level.ok;
        for (Level level : levels) if (level.compareTo(result) > 0) result = level;
        return result;
    }

    private static Map<String, Long> metrics(Map<String, Object> row, String... keys) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String key : keys) out.put(key, ((Number) row.get(key)).longValue());
        return out;
    }

    private static String queueMessage(Map<String, Long> m) {
        return m.get("ready") + " hazır, " + m.get("running") + " çalışıyor, " + m.get("dead")
            + " başarısız (DEAD); en eski hazır kayıt " + (m.get("oldest") / 60) + " dk bekliyor.";
    }

    private static String trim(String error) {
        if (error == null) return null;
        return error.length() <= 200 ? error : error.substring(0, 200);
    }
}
