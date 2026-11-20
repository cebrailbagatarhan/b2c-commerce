package com.harf29.commerce.orderexport;

import com.harf29.commerce.notification.NotificationQueueService;
import com.harf29.commerce.orderexport.OrderExportGateway.Line;
import com.harf29.commerce.orderexport.OrderExportGateway.OrderExportPayload;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * State machine of {@code order_export_jobs}. Every method is a short transaction; the ERP call
 * itself happens in {@link OrderExportWorker} outside any transaction. A paid order is never lost:
 * the job is created in the same transaction that marks the order PAID and only ever moves
 * forward through retries (or to DEAD, which still needs an operator, never silently dropping it).
 */
@Service
public class OrderExportService {
    public static final String EXTERNAL_KEY_PREFIX = "b2c:";
    static final String ACTION_RETRY = "order_export.retry";
    static final String ACTION_MANUAL = "order_export.manual";
    static final String TARGET = "ORDER_EXPORT";
    static final Set<String> STATUSES = Set.of("PENDING", "IN_PROGRESS", "EXPORTED", "FAILED", "DEAD");

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final OrderExportProperties properties;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;

    public OrderExportService(
        JdbcTemplate jdbc,
        OrderExportProperties properties,
        StaffAuditRepository audit,
        ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.properties = properties;
        this.audit = audit;
        this.json = json;
    }

    // ---- enqueue ---------------------------------------------------------

    /**
     * Creates the export job for a PAID order, exactly once (order_id and external_key are unique).
     * Orders in any other state (including PAYMENT_REVIEW) never get a job: they are exported only
     * after they genuinely become PAID. Call inside the transaction that marks the order paid.
     *
     * @return true when this call created the job
     */
    @Transactional
    public boolean enqueueIfPaid(long orderId) {
        return jdbc.update("""
            insert into order_export_jobs(order_id, external_key)
            select o.id, ? || o.order_key from commerce_orders o
            where o.id = ? and o.status = 'PAID'
            on conflict (order_id) do nothing
            """, EXTERNAL_KEY_PREFIX, orderId) == 1;
    }

    // ---- worker side -----------------------------------------------------

    public record Claimed(
        long id, long orderId, String externalKey, int attempts, boolean outcomeUnknown, String workerId
    ) {}

    /**
     * Claims the next due job (PENDING/FAILED whose time came, or IN_PROGRESS with an expired
     * lease) with SKIP LOCKED. A recovered IN_PROGRESS job is marked outcome_unknown because the
     * dead worker may have reached the ERP. Jobs that already used all attempts become DEAD.
     */
    @Transactional
    public Optional<Claimed> claim(String workerId) {
        int lease = Math.max(5, properties.getLeaseSeconds());
        List<Claimed> rows = jdbc.query("""
            with c as materialized (
                select id from order_export_jobs
                where (status in ('PENDING', 'FAILED') and next_attempt_at <= now())
                   or (status = 'IN_PROGRESS' and lease_expires_at < now())
                order by next_attempt_at, id
                for update skip locked
                limit 1
            )
            update order_export_jobs j
            set attempts = j.attempts + 1,
                outcome_unknown = j.outcome_unknown or j.status = 'IN_PROGRESS',
                status = 'IN_PROGRESS',
                locked_at = now(),
                locked_by = ?,
                lease_expires_at = now() + make_interval(secs => ?),
                last_attempt_at = now(),
                updated_at = now()
            from c
            where j.id = c.id
            returning j.id, j.order_id, j.external_key, j.attempts, j.outcome_unknown
            """,
            (rs, n) -> new Claimed(
                rs.getLong("id"), rs.getLong("order_id"), rs.getString("external_key"),
                rs.getInt("attempts"), rs.getBoolean("outcome_unknown"), workerId
            ),
            workerId, (double) lease);
        if (rows.isEmpty()) return Optional.empty();
        Claimed claimed = rows.getFirst();
        if (claimed.attempts() > Math.max(1, properties.getMaxAttempts())) {
            jdbc.update("""
                update order_export_jobs
                set status = 'DEAD', locked_at = null, locked_by = null, lease_expires_at = null,
                    last_error = 'Deneme hakkı bitti (işçi yarıda kesildi).', updated_at = now()
                where id = ? and locked_by = ? and status = 'IN_PROGRESS'
                """, claimed.id(), workerId);
            return Optional.empty();
        }
        return Optional.of(claimed);
    }

    /** Lease heartbeat; false when this worker no longer owns the job. */
    @Transactional
    public boolean extendLease(Claimed claimed) {
        return jdbc.update("""
            update order_export_jobs
            set lease_expires_at = now() + make_interval(secs => ?), updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, (double) Math.max(5, properties.getLeaseSeconds()), claimed.id(), claimed.workerId()) == 1;
    }

    /** Builds the ERP payload from immutable order snapshots only (never live catalog rows). */
    @Transactional(readOnly = true)
    public OrderExportPayload buildPayload(Claimed claimed) {
        return jdbc.query("""
            select order_key, currency, paid_at, shipping_method, coupon_code, merchandise_gross, discount,
                   shipping_gross, net_total, vat_total, grand_total,
                   shipping_address_snapshot::text as shipping, billing_address_snapshot::text as billing,
                   billing_profile_snapshot::text as profile
            from commerce_orders where id = ?
            """, (rs, n) -> new OrderExportPayload(
            claimed.externalKey(), rs.getString("order_key"), rs.getString("currency"),
            rs.getObject("paid_at", OffsetDateTime.class), rs.getString("shipping_method"),
            rs.getString("coupon_code"), rs.getBigDecimal("merchandise_gross"), rs.getBigDecimal("discount"),
            rs.getBigDecimal("shipping_gross"), rs.getBigDecimal("net_total"), rs.getBigDecimal("vat_total"),
            rs.getBigDecimal("grand_total"), parse(rs.getString("shipping")), parse(rs.getString("billing")),
            parse(rs.getString("profile")), lines(claimed.orderId())
        ), claimed.orderId()).stream().findFirst()
            .orElseThrow(() -> new IllegalStateException("Sipariş bulunamadı: " + claimed.orderId()));
    }

    private List<Line> lines(long orderId) {
        return jdbc.query("""
            select line_no, sku_code, product_name, quantity, unit_gross, vat_rate, original_gross,
                   discount, net, vat, gross, sale_unit, package_quantity
            from commerce_order_lines where order_id = ? order by line_no
            """, (rs, n) -> new Line(
            rs.getInt("line_no"), rs.getString("sku_code"), rs.getString("product_name"),
            rs.getBigDecimal("quantity"), rs.getBigDecimal("unit_gross"), rs.getBigDecimal("vat_rate"),
            rs.getBigDecimal("original_gross"), rs.getBigDecimal("discount"), rs.getBigDecimal("net"),
            rs.getBigDecimal("vat"), rs.getBigDecimal("gross"),
            rs.getString("sale_unit"), rs.getBigDecimal("package_quantity")
        ), orderId);
    }

    private JsonNode parse(String text) {
        return text == null ? null : json.readTree(text);
    }

    @Transactional
    public boolean finishExported(Claimed claimed, String documentRef) {
        return jdbc.update("""
            update order_export_jobs
            set status = 'EXPORTED', erp_document_ref = ?, export_method = 'AUTOMATIC', exported_at = now(),
                outcome_unknown = false, last_error = null, next_attempt_at = now(),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, documentRef, claimed.id(), claimed.workerId()) == 1;
    }

    /**
     * Records a failed attempt. {@code permanent} or an exhausted attempt budget makes the job DEAD
     * (visible to operators, retry-able by hand); otherwise it is FAILED and due again after an
     * exponential backoff. {@code outcomeUnknown} forces a status query before the next export.
     */
    @Transactional
    public String finishFailure(Claimed claimed, Throwable error, boolean permanent, boolean outcomeUnknown) {
        boolean dead = permanent || claimed.attempts() >= Math.max(1, properties.getMaxAttempts());
        long delay = backoffSeconds(claimed.attempts());
        String message = NotificationQueueService.sanitizeError(error);
        String status = dead ? "DEAD" : "FAILED";
        jdbc.update("""
            update order_export_jobs
            set status = ?, outcome_unknown = ?, last_error = ?,
                next_attempt_at = now() + make_interval(secs => ?),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, status, outcomeUnknown, message, (double) delay, claimed.id(), claimed.workerId());
        return status;
    }

    long backoffSeconds(int attempts) {
        long base = Math.max(1, properties.getBackoffBaseSeconds());
        long max = Math.max(base, properties.getBackoffMaxSeconds());
        long delay = base;
        for (int i = 1; i < attempts && delay < max; i++) delay = Math.min(max, delay * 2);
        return delay;
    }

    /** Disabled gateway: keep jobs waiting with a clear reason; no attempt is consumed. */
    @Transactional
    public int noteGatewayDisabled() {
        return jdbc.update("""
            update order_export_jobs set last_error = ?, updated_at = now()
            where status = 'PENDING' and last_error is distinct from ?
            """, DisabledOrderExportGateway.MESSAGE, DisabledOrderExportGateway.MESSAGE);
    }

    // ---- customer view ---------------------------------------------------

    public record CustomerNotice(String state, String message) {}

    /** Neutral customer wording; never exposes ERP references, errors or retry state. */
    @Transactional(readOnly = true)
    public CustomerNotice customerNotice(long orderId, String orderStatus) {
        if (!"PAID".equals(orderStatus)) return null;
        List<String> status = jdbc.query(
            "select status from order_export_jobs where order_id = ?", (rs, n) -> rs.getString(1), orderId);
        if (!status.isEmpty() && "EXPORTED".equals(status.getFirst())) {
            return new CustomerNotice("PROCESSING", "Siparişiniz işleme alındı.");
        }
        return new CustomerNotice("RECEIVED", "Siparişiniz alındı; işleme alınması bekleniyor.");
    }

    // ---- admin -----------------------------------------------------------

    public record Item(
        long id, String orderKey, String orderStatus, java.math.BigDecimal grandTotal, String currency,
        String externalKey, String status, int attempts, OffsetDateTime nextAttemptAt, boolean outcomeUnknown,
        String erpDocumentRef, String exportMethod, String manualNote, String lastError,
        OffsetDateTime lastAttemptAt, OffsetDateTime exportedAt, OffsetDateTime createdAt
    ) {}

    public record Page(List<Item> items, int page, int size, boolean hasNext, Map<String, Long> counts,
                       boolean gatewayEnabled) {}

    public record Detail(boolean exists, Item job, boolean gatewayEnabled, String gatewayProvider) {}

    public record ActionResult(boolean changed, String status) {}

    private static final String SELECT = """
        select j.id, o.order_key, o.status as order_status, o.grand_total, o.currency, j.external_key, j.status,
               j.attempts, j.next_attempt_at, j.outcome_unknown, j.erp_document_ref, j.export_method,
               j.manual_note, j.last_error, j.last_attempt_at, j.exported_at, j.created_at
        from order_export_jobs j join commerce_orders o on o.id = j.order_id
        """;

    private static Item map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Item(
            rs.getLong("id"), rs.getString("order_key"), rs.getString("order_status"),
            rs.getBigDecimal("grand_total"), rs.getString("currency"), rs.getString("external_key"),
            rs.getString("status"), rs.getInt("attempts"), rs.getObject("next_attempt_at", OffsetDateTime.class),
            rs.getBoolean("outcome_unknown"), rs.getString("erp_document_ref"), rs.getString("export_method"),
            rs.getString("manual_note"), rs.getString("last_error"),
            rs.getObject("last_attempt_at", OffsetDateTime.class), rs.getObject("exported_at", OffsetDateTime.class),
            rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    @Transactional(readOnly = true)
    public Page list(String status, String q, int page, int size, boolean gatewayEnabled) {
        String normalized = status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.isEmpty() && !STATUSES.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz durum filtresi.");
        }
        int safeSize = Math.min(100, Math.max(1, size));
        int safePage = Math.max(0, page);
        String query = q == null ? "" : q.trim();
        if (query.length() > 64) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arama ifadesi çok uzun.");
        var params = new MapSqlParameterSource()
            .addValue("status", normalized)
            .addValue("q", query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%")
            .addValue("hasQ", !query.isEmpty())
            .addValue("limit", safeSize + 1)
            .addValue("offset", (long) safePage * safeSize);
        List<Item> rows = named.query(SELECT + """
            where (:status = '' or j.status = :status)
              and (not :hasQ or o.order_key like :q escape '\\' or j.erp_document_ref like :q escape '\\')
            order by j.created_at desc, j.id desc
            limit :limit offset :offset
            """, params, OrderExportService::map);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String s : List.of("PENDING", "IN_PROGRESS", "FAILED", "DEAD", "EXPORTED")) counts.put(s, 0L);
        jdbc.query("select status, count(*) from order_export_jobs group by status",
            rs -> { counts.put(rs.getString(1), rs.getLong(2)); });
        boolean hasNext = rows.size() > safeSize;
        return new Page(hasNext ? rows.subList(0, safeSize) : rows, safePage, safeSize, hasNext, counts, gatewayEnabled);
    }

    @Transactional(readOnly = true)
    public Detail detail(String orderKey, boolean gatewayEnabled, String provider) {
        List<Item> found = jdbc.query(SELECT + " where o.order_key = ?", OrderExportService::map, orderKey);
        if (found.isEmpty()) {
            boolean orderExists = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from commerce_orders where order_key = ?)", Boolean.class, orderKey));
            if (!orderExists) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı.");
            return new Detail(false, null, gatewayEnabled, provider);
        }
        return new Detail(true, found.getFirst(), gatewayEnabled, provider);
    }

    /**
     * "Yeniden dene": PENDING/FAILED/DEAD job becomes immediately due. Idempotent; only a real
     * transition is audited. A DEAD job gets a fresh attempt budget; outcome_unknown is kept so a
     * status query still precedes any new export.
     */
    @Transactional
    public ActionResult retry(long staffId, String orderKey) {
        Locked job = lock(orderKey);
        if ("EXPORTED".equals(job.status) || "IN_PROGRESS".equals(job.status)) {
            return new ActionResult(false, job.status);
        }
        boolean alreadyDue = "PENDING".equals(job.status) && job.dueNow;
        if (alreadyDue) return new ActionResult(false, job.status);
        jdbc.update("""
            update order_export_jobs
            set status = 'PENDING', next_attempt_at = now(), attempts = case when status = 'DEAD' then 0 else attempts end,
                updated_at = now()
            where id = ?
            """, job.id);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("previousStatus", job.status);
        metadata.put("previousAttempts", job.attempts);
        audit.record(staffId, ACTION_RETRY, TARGET, orderKey, metadata);
        return new ActionResult(true, "PENDING");
    }

    /** "Elle aktarıldı": exceptional manual handling; reference and note are mandatory and audited. */
    @Transactional
    public ActionResult markManual(long staffId, String orderKey, String reference, String note) {
        String ref = reference == null ? "" : reference.trim();
        String text = note == null ? "" : note.trim();
        if (ref.isEmpty() || ref.length() > 200 || ref.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ERP belge referansı zorunludur (en fazla 200 karakter).");
        }
        if (text.length() < 5 || text.length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not en az 5, en fazla 1000 karakter olmalıdır.");
        }
        Locked job = lock(orderKey);
        if ("EXPORTED".equals(job.status)) {
            String existing = jdbc.queryForObject(
                "select erp_document_ref from order_export_jobs where id = ?", String.class, job.id);
            if (ref.equals(existing)) return new ActionResult(false, "EXPORTED");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Sipariş zaten farklı bir ERP referansıyla aktarılmış.");
        }
        if ("IN_PROGRESS".equals(job.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aktarım şu anda işleniyor; birkaç dakika sonra tekrar deneyin.");
        }
        jdbc.update("""
            update order_export_jobs
            set status = 'EXPORTED', erp_document_ref = ?, export_method = 'MANUAL', manual_note = ?,
                manual_by_staff_id = ?, exported_at = now(), outcome_unknown = false, last_error = null,
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ?
            """, ref, text, staffId, job.id);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("previousStatus", job.status);
        metadata.put("erpReference", ref);
        metadata.put("note", text);
        audit.record(staffId, ACTION_MANUAL, TARGET, orderKey, metadata);
        return new ActionResult(true, "EXPORTED");
    }

    private record Locked(long id, String status, int attempts, boolean dueNow) {}

    private Locked lock(String orderKey) {
        return jdbc.query("""
            select j.id, j.status, j.attempts, j.next_attempt_at <= now() as due
            from order_export_jobs j join commerce_orders o on o.id = j.order_id
            where o.order_key = ? for update of j
            """, (rs, n) -> new Locked(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4)), orderKey)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu sipariş için aktarım kaydı yok."));
    }
}
