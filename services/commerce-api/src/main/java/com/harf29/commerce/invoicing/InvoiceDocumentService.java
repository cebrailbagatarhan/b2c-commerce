package com.harf29.commerce.invoicing;

import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFile;
import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFormat;
import com.harf29.commerce.invoicing.InvoiceGateway.InvoicePayload;
import com.harf29.commerce.invoicing.InvoiceGateway.IssueResult;
import com.harf29.commerce.invoicing.InvoiceGateway.Line;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.storage.PrivateDocumentKeys;
import com.harf29.commerce.storage.PrivateDocumentStore;
import com.harf29.commerce.storage.PrivateDocumentStores;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * State machine of {@code invoice_documents}. Every method is a short transaction; the provider call
 * itself happens in {@link InvoiceWorker} outside any transaction. A legal document is never issued
 * twice: one SALE row per order (unique index), a stable idempotency key for the provider, and a
 * provider status query before any resend when the previous outcome is unknown.
 *
 * <p>Errors are stored as a class and a short code only; raw provider/exception text (which could echo
 * personal data) is neither stored nor logged.
 */
@Service
public class InvoiceDocumentService {
    private static final Logger log = LoggerFactory.getLogger(InvoiceDocumentService.class);
    public static final String KEY_PREFIX = "b2c-inv:";
    static final String TARGET = "INVOICE";

    private final JdbcTemplate jdbc;
    private final InvoiceProperties properties;
    private final InvoiceGateway gateway;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;
    private final PrivateDocumentStores stores;

    public InvoiceDocumentService(
        JdbcTemplate jdbc, InvoiceProperties properties, InvoiceGateway gateway,
        StaffAuditRepository audit, ObjectMapper json, PrivateDocumentStores stores
    ) {
        this.stores = stores;
        this.jdbc = jdbc;
        this.properties = properties;
        this.gateway = gateway;
        this.audit = audit;
        this.json = json;
    }

    // ---- enqueue ---------------------------------------------------------

    /**
     * Creates the SALE document job for a paid order whose preparation is ready (profile present),
     * exactly once. Safe under concurrent manual and automatic triggers: the unique index decides.
     *
     * @return true when this call created the job
     */
    @Transactional
    public boolean enqueue(long orderId, String source, Long staffId) {
        // Lock the order row first, like every other invoice path: inserting straight away takes only a
        // FK key-share lock, which deadlocks against a concurrent manual trigger waiting for FOR UPDATE.
        jdbc.queryForList("select id from commerce_orders where id = ? for update", Long.class, orderId);
        return jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source, requested_by_staff_id)
            select o.id, p.id, 'SALE', ? || o.order_key, ?, ?
            from commerce_orders o join invoice_preparations p on p.order_id = o.id
            where o.id = ? and o.status = 'PAID' and p.status = 'WAITING_PROVIDER'
              and o.billing_profile_snapshot is not null
            on conflict do nothing
            """, KEY_PREFIX, source, staffId, orderId) == 1;
    }

    /** Called when a preparation becomes ready; does nothing unless INVOICE_AUTO_ISSUE is on. */
    @Transactional
    public boolean enqueueAutoIfEnabled(long orderId) {
        return properties.isAutoIssue() && enqueue(orderId, "AUTO", null);
    }

    public record ActionResult(boolean changed, String status) {}

    /** "Fatura kes": queues the document for the worker. Idempotent; only the first request is audited. */
    @Transactional
    public ActionResult issueManually(long staffId, String orderKey) {
        if (!gateway.enabled()) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura sağlayıcısı yapılandırılmadı; fatura kesilemez.");
        }
        OrderLock order = lockOrder(orderKey);
        Optional<String> existing = jdbc.query(
            "select status from invoice_documents where order_id = ? and kind = 'SALE'",
            (rs, n) -> rs.getString(1), order.id()).stream().findFirst();
        if (existing.isPresent()) return new ActionResult(false, existing.get());
        if (!"PAID".equals(order.status())) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Yalnız ödenmiş sipariş için fatura kesilebilir.");
        }
        String prep = jdbc.query("select status from invoice_preparations where order_id = ?",
            (rs, n) -> rs.getString(1), order.id()).stream().findFirst().orElse(null);
        if (prep == null) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Önce hazırlık kaydı oluşturulmalıdır.");
        }
        if (!"WAITING_PROVIDER".equals(prep)) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura bilgileri eksik; önce fatura bilgisi düzeltilmelidir.");
        }
        boolean created = enqueue(order.id(), "MANUAL", staffId);
        if (created) audit.record(staffId, "INVOICE_ISSUE_REQUESTED", TARGET, orderKey, Map.of("source", "MANUAL"));
        return new ActionResult(created, "PENDING");
    }

    /**
     * "Yeniden dene": FAILED/DEAD/REJECTED (or a waiting PENDING) document becomes immediately due.
     * outcome_unknown is kept, so a status query still precedes any new issue request.
     */
    @Transactional
    public ActionResult retry(long staffId, String orderKey) {
        if (!gateway.enabled()) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura sağlayıcısı yapılandırılmadı; yeniden denenemez.");
        }
        Locked doc = jdbc.query("""
            select d.id, d.status, d.attempts, d.next_attempt_at <= now() as due
            from invoice_documents d join commerce_orders o on o.id = d.order_id
            where o.order_key = ? and d.kind = 'SALE' for update of d
            """, (rs, n) -> new Locked(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4)), orderKey)
            .stream().findFirst()
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Bu sipariş için fatura işi yok."));
        if (!List.of("FAILED", "DEAD", "REJECTED", "PENDING").contains(doc.status())
            || ("PENDING".equals(doc.status()) && doc.due())) {
            return new ActionResult(false, doc.status());
        }
        jdbc.update("""
            update invoice_documents
            set status = 'PENDING', next_attempt_at = now(),
                attempts = case when status in ('DEAD', 'REJECTED') then 0 else attempts end,
                updated_at = now()
            where id = ?
            """, doc.id());
        audit.record(staffId, "INVOICE_RETRY", TARGET, orderKey,
            Map.of("previousStatus", doc.status(), "previousAttempts", doc.attempts()));
        return new ActionResult(true, "PENDING");
    }

    private record Locked(long id, String status, int attempts, boolean due) {}

    private record OrderLock(long id, String status) {}

    private OrderLock lockOrder(String orderKey) {
        return jdbc.query("select id, status from commerce_orders where order_key = ? for update",
            (rs, n) -> new OrderLock(rs.getLong(1), rs.getString(2)), orderKey)
            .stream().findFirst()
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
    }

    // ---- worker side -----------------------------------------------------

    public record Claimed(
        long id, long orderId, String orderKey, String idempotencyKey, int attempts, boolean outcomeUnknown,
        String triggerSource, String workerId, String kind, String documentKey, String originalProviderDocumentId
    ) {
        public boolean isSale() { return "SALE".equals(kind); }
    }

    /**
     * Claims the next due document (PENDING/FAILED whose time came, or IN_PROGRESS with an expired
     * lease) with SKIP LOCKED. Due-ness is decided by the database clock. A recovered IN_PROGRESS job
     * is marked outcome_unknown because the dead worker may have reached the provider.
     */
    @Transactional
    public Optional<Claimed> claim(String workerId) {
        int lease = Math.max(5, properties.getLeaseSeconds());
        List<Claimed> rows = jdbc.query("""
            with c as materialized (
                select id from invoice_documents
                where (
                    (status in ('PENDING', 'FAILED') and next_attempt_at <= now())
                    or (status = 'IN_PROGRESS' and lease_expires_at < now()))
                order by next_attempt_at, id
                for update skip locked
                limit 1
            )
            update invoice_documents j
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
            returning j.id, j.order_id, (select order_key from commerce_orders where id = j.order_id) as order_key,
                      j.idempotency_key, j.attempts, j.outcome_unknown, j.trigger_source, j.kind, j.document_key,
                      (select s.provider_document_id from invoice_documents s where s.id = j.original_document_id) as original_provider_id
            """,
            (rs, n) -> new Claimed(
                rs.getLong("id"), rs.getLong("order_id"), rs.getString("order_key"), rs.getString("idempotency_key"),
                rs.getInt("attempts"), rs.getBoolean("outcome_unknown"), rs.getString("trigger_source"), workerId,
                rs.getString("kind"), rs.getString("document_key"), rs.getString("original_provider_id")
            ),
            workerId, (double) lease);
        if (rows.isEmpty()) return Optional.empty();
        Claimed claimed = rows.getFirst();
        if (claimed.attempts() > Math.max(1, properties.getMaxAttempts())) {
            jdbc.update("""
                update invoice_documents
                set status = 'DEAD', locked_at = null, locked_by = null, lease_expires_at = null,
                    error_class = 'EXHAUSTED', error_code = 'attempts_exhausted',
                    last_error = 'Deneme hakkı bitti (işçi yarıda kesildi).', updated_at = now()
                where id = ? and locked_by = ? and status = 'IN_PROGRESS'
                """, claimed.id(), workerId);
            return Optional.empty();
        }
        return Optional.of(claimed);
    }

    /** Lease heartbeat; false when this worker no longer owns the document. */
    @Transactional
    public boolean extendLease(Claimed claimed) {
        return jdbc.update("""
            update invoice_documents
            set lease_expires_at = now() + make_interval(secs => ?), updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, (double) Math.max(5, properties.getLeaseSeconds()), claimed.id(), claimed.workerId()) == 1;
    }

    /** Builds the provider payload from immutable order snapshots only (never live catalog rows or the customer profile). */
    @Transactional(readOnly = true)
    public InvoicePayload buildPayload(Claimed claimed) {
        if (!claimed.isSale()) return buildCreditPayload(claimed);
        return jdbc.query("""
            select order_key, currency, paid_at, shipping_method, coupon_code, merchandise_gross, discount,
                   shipping_gross, net_total, vat_total, grand_total,
                   shipping_address_snapshot::text as shipping, billing_address_snapshot::text as billing,
                   billing_profile_snapshot::text as profile
            from commerce_orders where id = ?
            """, (rs, n) -> new InvoicePayload(
            claimed.idempotencyKey(), rs.getString("order_key"), rs.getString("currency"),
            rs.getObject("paid_at", OffsetDateTime.class), rs.getString("shipping_method"),
            rs.getString("coupon_code"), rs.getBigDecimal("merchandise_gross"), rs.getBigDecimal("discount"),
            rs.getBigDecimal("shipping_gross"), rs.getBigDecimal("net_total"), rs.getBigDecimal("vat_total"),
            rs.getBigDecimal("grand_total"), parse(rs.getString("shipping")), parse(rs.getString("billing")),
            parse(rs.getString("profile")), lines(claimed.orderId()), "SALE", null, null
        ), claimed.orderId()).stream().findFirst()
            .orElseThrow(() -> new IllegalStateException("Sipariş bulunamadı: " + claimed.orderId()));
    }

    /**
     * Payload of a RETURN document, built only from the snapshot stored with the document (the refund's own
     * lines and tax) plus the order's frozen address / billing snapshots. CANCEL documents send no payload (the
     * provider cancels the original by reference); their snapshot is kept for the audit trail.
     */
    private InvoicePayload buildCreditPayload(Claimed claimed) {
        return jdbc.query("""
            select o.order_key, o.currency, o.paid_at, o.shipping_method, o.coupon_code,
                   o.shipping_address_snapshot::text as shipping, o.billing_address_snapshot::text as billing,
                   o.billing_profile_snapshot::text as profile, d.snapshot::text as snapshot, d.reason,
                   (select s.document_number from invoice_documents s where s.id = d.original_document_id) as original_number
            from invoice_documents d join commerce_orders o on o.id = d.order_id where d.id = ?
            """, (rs, n) -> {
                JsonNode snapshot = parse(rs.getString("snapshot"));
                List<Line> lines = new ArrayList<>();
                BigDecimal merchandise = BigDecimal.ZERO;
                for (JsonNode node : snapshot.path("lines")) {
                    BigDecimal gross = decimal(node, "gross");
                    merchandise = merchandise.add(gross);
                    JsonNode pack = node.path("packageQuantity");
                    lines.add(new Line(node.path("lineNo").asInt(), node.path("skuCode").asString(),
                        node.path("productName").asString(), decimal(node, "quantity"), decimal(node, "unitGross"),
                        decimal(node, "vatRate"), gross, BigDecimal.ZERO.setScale(2), decimal(node, "net"),
                        decimal(node, "vat"), gross, node.path("saleUnit").asString(null),
                        pack.isNull() || pack.isMissingNode() ? null : new BigDecimal(pack.asString())));
                }
                JsonNode shipping = snapshot.path("shipping");
                BigDecimal shippingGross = shipping.isObject() ? decimal(shipping, "gross") : BigDecimal.ZERO.setScale(2);
                JsonNode totals = snapshot.path("totals");
                return new InvoicePayload(
                    claimed.idempotencyKey(), rs.getString("order_key"), rs.getString("currency"),
                    rs.getObject("paid_at", OffsetDateTime.class), rs.getString("shipping_method"),
                    rs.getString("coupon_code"), merchandise, BigDecimal.ZERO.setScale(2), shippingGross,
                    decimal(totals, "net"), decimal(totals, "vat"), decimal(totals, "gross"),
                    parse(rs.getString("shipping")), parse(rs.getString("billing")), parse(rs.getString("profile")),
                    lines, claimed.kind(), rs.getString("original_number"), rs.getString("reason"));
            }, claimed.id()).stream().findFirst()
            .orElseThrow(() -> new IllegalStateException("Belge bulunamadı: " + claimed.id()));
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return new BigDecimal(node.path(field).asString());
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

    /** @return true when this worker recorded the ISSUED state. */
    @Transactional
    public boolean finishIssued(Claimed claimed, IssueResult result) {
        if (result.providerDocumentId() == null || result.providerDocumentId().isBlank()
            || result.documentNumber() == null || result.documentNumber().isBlank()) {
            return false;
        }
        boolean done = jdbc.update("""
            update invoice_documents
            set status = 'ISSUED', provider_id = ?, provider_document_id = ?, document_number = ?, ettn = ?,
                issued_at = now(), outcome_unknown = false, error_class = null, error_code = null, last_error = null,
                next_attempt_at = now(), locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, gateway.providerId(), clip(result.providerDocumentId(), 120), clip(result.documentNumber(), 64),
            result.ettn(), claimed.id(), claimed.workerId()) == 1;
        if (done) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("documentNumber", clip(result.documentNumber(), 64));
            metadata.put("trigger", claimed.triggerSource());
            if (claimed.isSale()) {
                audit.record(null, "INVOICE_ISSUED", TARGET, claimed.orderKey(), metadata);
            } else {
                metadata.put("kind", claimed.kind());
                metadata.put("order", claimed.orderKey());
                if ("CANCEL".equals(claimed.kind())) {
                    // The sales invoice is void once its cancellation document exists.
                    jdbc.update("""
                        update invoice_documents set status = 'CANCELLED', updated_at = now()
                        where id = (select original_document_id from invoice_documents where id = ?) and status = 'ISSUED'
                        """, claimed.id());
                }
                audit.record(null, "INVOICE_CREDIT_ISSUED", InvoiceCreditService.TARGET, claimed.documentKey(), metadata);
            }
        }
        return done;
    }

    /** The provider accepted the request but has not finished: query again later, never re-issue blindly. */
    @Transactional
    public void markProcessing(Claimed claimed) {
        long delay = backoffSeconds(claimed.attempts());
        boolean dead = claimed.attempts() >= Math.max(1, properties.getMaxAttempts());
        jdbc.update("""
            update invoice_documents
            set status = ?, outcome_unknown = true, error_class = 'PROCESSING', error_code = 'provider_processing',
                last_error = ?, next_attempt_at = now() + make_interval(secs => ?),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, dead ? "DEAD" : "PENDING", summary("PROCESSING"), (double) delay, claimed.id(), claimed.workerId());
    }

    /** Permanent provider refusal: REJECTED needs a person (correct the data, then retry). */
    @Transactional
    public void finishRejected(Claimed claimed, String code) {
        jdbc.update("""
            update invoice_documents
            set status = 'REJECTED', outcome_unknown = false, error_class = 'REJECTED', error_code = ?,
                last_error = ?, locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, sanitizeCode(code), summary("REJECTED"), claimed.id(), claimed.workerId());
    }

    /**
     * Records a failed attempt. An exhausted attempt budget makes the document DEAD (visible to
     * operators, retry-able by hand); otherwise it is FAILED and due again after an exponential
     * backoff. {@code outcomeUnknown} forces a status query before the next issue request.
     */
    @Transactional
    public String finishFailure(Claimed claimed, String errorClass, String code, boolean outcomeUnknown) {
        boolean dead = claimed.attempts() >= Math.max(1, properties.getMaxAttempts());
        long delay = backoffSeconds(claimed.attempts());
        String status = dead ? "DEAD" : "FAILED";
        jdbc.update("""
            update invoice_documents
            set status = ?, outcome_unknown = ?, error_class = ?, error_code = ?, last_error = ?,
                next_attempt_at = now() + make_interval(secs => ?),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, status, outcomeUnknown, errorClass, sanitizeCode(code), summary(errorClass), (double) delay,
            claimed.id(), claimed.workerId());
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
            update invoice_documents set error_class = 'PROVIDER_DISABLED', error_code = 'provider_disabled',
                last_error = ?, updated_at = now()
            where status = 'PENDING' and error_class is distinct from 'PROVIDER_DISABLED'
            """, DisabledInvoiceGateway.MESSAGE);
    }

    static String summary(String errorClass) {
        return switch (errorClass == null ? "" : errorClass) {
            case "TRANSIENT" -> "Sağlayıcı geçici olarak kullanılamıyor.";
            case "TIMEOUT" -> "Sağlayıcı zamanında yanıt vermedi; sonuç belirsiz.";
            case "REJECTED" -> "Sağlayıcı belgeyi reddetti; bilgileri kontrol edin.";
            case "PROCESSING" -> "Sağlayıcı belgeyi hâlâ işliyor.";
            case "MISSING_REFERENCE" -> "Sağlayıcı belge referansı döndürmedi.";
            case "PROVIDER_DISABLED" -> DisabledInvoiceGateway.MESSAGE;
            default -> "Beklenmeyen hata.";
        };
    }

    /** Codes are short identifiers; anything else (spaces, personal data) is dropped. */
    static String sanitizeCode(String code) {
        if (code == null || code.isBlank()) return "unknown";
        String cleaned = code.replaceAll("[^A-Za-z0-9_.-]", "_");
        return cleaned.length() <= 64 ? cleaned : cleaned.substring(0, 64);
    }

    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    // ---- files -----------------------------------------------------------

    /** Stores the provider file after validation; returns false (and stores nothing) when it is unusable. */
    public boolean storeFile(long documentId, DocumentFile file) {
        byte[] bytes = file == null ? null : file.content();
        if (bytes == null || bytes.length == 0 || bytes.length > Math.max(1024, properties.getMaxDocumentBytes())) {
            log.warn("Fatura belgesi dosyası reddedildi: boyut sınırı veya boş içerik (belge {}).", documentId);
            return false;
        }
        boolean looksRight = switch (file.format()) {
            case PDF -> bytes.length > 5 && new String(bytes, 0, 5, StandardCharsets.ISO_8859_1).equals("%PDF-");
            case XML -> new String(bytes, 0, Math.min(bytes.length, 64), StandardCharsets.UTF_8).stripLeading().startsWith("<");
        };
        if (!looksRight) {
            log.warn("Fatura belgesi dosyası reddedildi: biçim beklenenle uyuşmuyor (belge {}).", documentId);
            return false;
        }
        String key = PrivateDocumentKeys.invoice(documentId, file.format().name());
        PrivateDocumentStore store = stores.active();
        boolean inline = stores.activeIsInline();
        if (!inline) {
            // Object first, row second: a row never points at bytes that were not stored. The key is deterministic,
            // so a repeated call overwrites the same object with the same content.
            store.put(key, file.format().contentType(), bytes);
        }
        jdbc.update("""
            insert into invoice_document_files(document_id, format, content_type, size_bytes, sha256, content,
                                               storage_backend, storage_key)
            values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (document_id, format) do nothing
            """, documentId, file.format().name(), file.format().contentType(), bytes.length, sha256(bytes),
            inline ? bytes : null, store.backend(), key);
        return true;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record FileContent(byte[] content, String contentType, String filename) {}

    record DocRef(long id, String status, String providerDocumentId, String number) {}

    private Optional<DocRef> docByOrderKey(String orderKey, Long accountId) {
        String sql = """
            select d.id, d.status, d.provider_document_id, d.document_number
            from invoice_documents d join commerce_orders o on o.id = d.order_id
            where o.order_key = ? and d.kind = 'SALE'
            """ + (accountId == null ? "" : " and o.account_id = ?");
        Object[] args = accountId == null ? new Object[] {orderKey} : new Object[] {orderKey, accountId};
        return jdbc.query(sql, (rs, n) -> new DocRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), args)
            .stream().findFirst();
    }

    /** Staff download (ADMIN/MANAGEMENT/SUPPORT enforced by the controller); every access is audited. */
    public FileContent downloadForStaff(long staffId, String orderKey, DocumentFormat format) {
        DocRef ref = docByOrderKey(orderKey, null)
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Bu sipariş için fatura belgesi yok."));
        if (!List.of("ISSUED", "CANCELLED").contains(ref.status()) || ref.providerDocumentId() == null) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura henüz düzenlenmedi.");
        }
        FileContent content = fileOrFetch(ref, format, "fatura-");
        audit.record(staffId, "INVOICE_DOCUMENT_DOWNLOADED", TARGET, orderKey,
            Map.of("format", format.name(), "documentNumber", ref.number()));
        return content;
    }

    /**
     * Customer download of their own PDF. Ownership is part of the query, so another customer's
     * (or an unknown) order is indistinguishable from "no document". Hidden while the provider is disabled.
     */
    public FileContent downloadForCustomer(long accountId, String orderKey) {
        if (!gateway.enabled()) throw new InvoiceException(HttpStatus.NOT_FOUND, "Fatura belgesi bulunamadı.");
        DocRef ref = docByOrderKey(orderKey, accountId)
            .filter(d -> "ISSUED".equals(d.status()))
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Fatura belgesi bulunamadı."));
        return fileOrFetch(ref, DocumentFormat.PDF, "fatura-");
    }

    FileContent fileOrFetch(DocRef ref, DocumentFormat format, String filenamePrefix) {
        Optional<byte[]> stored = loadFile(ref.id(), format);
        byte[] bytes;
        if (stored.isPresent()) {
            bytes = stored.get();
        } else {
            if (!gateway.enabled()) throw new InvoiceException(HttpStatus.NOT_FOUND, "Belge dosyası bulunamadı.");
            try {
                DocumentFile fetched = gateway.fetchDocument(ref.providerDocumentId(), format);
                if (!storeFile(ref.id(), fetched)) throw new InvoiceException(HttpStatus.BAD_GATEWAY, "Belge dosyası alınamadı.");
                bytes = fetched.content();
            } catch (InvoiceException e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Fatura belgesi sağlayıcıdan alınamadı: {}", e.getClass().getSimpleName());
                throw new InvoiceException(HttpStatus.BAD_GATEWAY, "Belge dosyası alınamadı.");
            }
        }
        String safe = ref.number() == null ? "belge" : ref.number().replaceAll("[^A-Za-z0-9._-]", "_");
        return new FileContent(bytes, format.contentType(), filenamePrefix + safe + "." + format.extension());
    }

    private Optional<byte[]> loadFile(long documentId, DocumentFormat format) {
        record Row(byte[] content, String backend, String key) {}
        return jdbc.query("select content, storage_backend, storage_key from invoice_document_files where document_id = ? and format = ?",
            (rs, n) -> new Row(rs.getBytes(1), rs.getString(2), rs.getString(3)), documentId, format.name()).stream().findFirst()
            .map(row -> row.content() != null ? row.content()
                : stores.forBackend(row.backend()).get(row.key())
                    .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Belge dosyası bulunamadı.")));
    }

    // ---- customer / privacy views ----------------------------------------

    public record DocState(String status, String documentNumber, boolean hasPdf) {}

    @Transactional(readOnly = true)
    public Optional<DocState> stateForOrder(long orderId) {
        return jdbc.query("""
            select d.status, d.document_number,
                   exists(select 1 from invoice_document_files f where f.document_id = d.id and f.format = 'PDF') as has_pdf
            from invoice_documents d where d.order_id = ? and d.kind = 'SALE'
            """, (rs, n) -> new DocState(rs.getString(1), rs.getString(2), rs.getBoolean(3)), orderId)
            .stream().findFirst();
    }

    public boolean providerEnabled() {
        return gateway.enabled();
    }
}
