package com.harf29.commerce.invoicing;

import com.harf29.commerce.invoicing.InvoiceDocumentService.ActionResult;
import com.harf29.commerce.invoicing.InvoiceDocumentService.DocRef;
import com.harf29.commerce.invoicing.InvoiceDocumentService.FileContent;
import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFormat;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Return / credit documents (iade faturası, kind RETURN) and cancellation documents (iptal belgesi,
 * kind CANCEL) of an already issued sales invoice. They are rows of {@code invoice_documents}, so the
 * existing {@link InvoiceWorker} state machine (lease, backoff, query-before-resend after a timeout,
 * provider rejection not retried automatically) applies unchanged.
 *
 * <p>Rules (all enforced under the order's advisory lock and by unique indexes):
 * <ul>
 *   <li>RETURN: one per refund, only for a SUCCEEDED refund of kind RETURN whose sales invoice is ISSUED.
 *       Lines and tax are snapshotted from the refund's own {@code payment_refund_lines}; nothing comes
 *       from the client. A goodwill refund has no line breakdown and gets no credit document.</li>
 *   <li>CANCEL: one per order, only for a cancelled order whose sales invoice is ISSUED. It voids the
 *       whole invoice, so it is refused once any RETURN document exists, and RETURN is refused after it.</li>
 * </ul>
 * Money is BigDecimal/NUMERIC. Tax shares follow the original line's own net/gross ratio; the net of a
 * partial refund is the difference of cumulative rounded shares, so fully refunding a line credits exactly
 * the invoiced net and vat (a refund that settles later than a lower-numbered one can differ by one kuruş).
 */
@Service
public class InvoiceCreditService {
    private static final Logger log = LoggerFactory.getLogger(InvoiceCreditService.class);
    public static final String RETURN_KEY_PREFIX = "b2c-inv-ret:";
    public static final String CANCEL_KEY_PREFIX = "b2c-inv-cnl:";
    static final String TARGET = "INVOICE_CREDIT";
    static final String CANCEL_REASON = "Sipariş iptali";
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final JdbcTemplate jdbc;
    private final InvoiceProperties properties;
    private final InvoiceGateway gateway;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;
    private final InvoiceDocumentService documents;

    public InvoiceCreditService(
        JdbcTemplate jdbc, InvoiceProperties properties, InvoiceGateway gateway, StaffAuditRepository audit,
        ObjectMapper json, InvoiceDocumentService documents
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.gateway = gateway;
        this.audit = audit;
        this.json = json;
        this.documents = documents;
    }

    // ---- creation ----------------------------------------------------------

    /** Result of a creation attempt. {@code blocked} is a customer-neutral operator message; never thrown on the auto path. */
    record Outcome(boolean created, String status, HttpStatus httpStatus, String blocked) {
        static Outcome queued() { return new Outcome(true, "PENDING", null, null); }
        static Outcome existing(String status) { return new Outcome(false, status, null, null); }
        static Outcome blocked(HttpStatus status, String message) { return new Outcome(false, null, status, message); }
    }

    private record Sale(long id, long preparationId, String status, String providerDocumentId, String number) {}

    private record OrderHead(
        long id, String key, String status, String fulfilmentStatus, String currency, BigDecimal shippingGross,
        BigDecimal netTotal, BigDecimal vatTotal, BigDecimal grandTotal
    ) {}

    private record RefundHead(
        long id, String kind, String status, BigDecimal amount, BigDecimal merchandise, BigDecimal shipping,
        String returnKey
    ) {}

    /** "İade faturası düzenle": queues the RETURN document of a successful refund. Idempotent; the first request is audited. */
    @Transactional
    public ActionResult issueReturnManually(long staffId, String refundKey) {
        if (!gateway.enabled()) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura sağlayıcısı yapılandırılmadı; iade faturası düzenlenemez.");
        }
        long orderId = jdbc.query("select order_id from payment_refunds where refund_key = ?",
                (rs, n) -> rs.getLong(1), refundKey).stream().findFirst()
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "İade kaydı bulunamadı."));
        Outcome outcome = createReturn(orderId, refundKey, "MANUAL", staffId);
        if (outcome.blocked() != null) throw new InvoiceException(outcome.httpStatus(), outcome.blocked());
        if (outcome.created()) {
            audit.record(staffId, "INVOICE_CREDIT_ISSUE_REQUESTED", TARGET, documentKeyOfRefund(refundKey),
                Map.of("kind", "RETURN", "source", "MANUAL", "refund", refundKey));
        }
        return new ActionResult(outcome.created(), outcome.created() ? "PENDING" : outcome.status());
    }

    /** "İptal belgesi düzenle": queues the CANCEL document of a cancelled order. Idempotent; the first request is audited. */
    @Transactional
    public ActionResult issueCancellationManually(long staffId, String orderKey) {
        if (!gateway.enabled()) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura sağlayıcısı yapılandırılmadı; iptal belgesi düzenlenemez.");
        }
        long orderId = jdbc.query("select id from commerce_orders where order_key = ?",
                (rs, n) -> rs.getLong(1), orderKey).stream().findFirst()
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        Outcome outcome = createCancellation(orderId, "MANUAL", staffId);
        if (outcome.blocked() != null) throw new InvoiceException(outcome.httpStatus(), outcome.blocked());
        if (outcome.created()) {
            audit.record(staffId, "INVOICE_CREDIT_ISSUE_REQUESTED", TARGET, documentKeyOfOrderCancel(orderId),
                Map.of("kind", "CANCEL", "source", "MANUAL", "order", orderKey));
        }
        return new ActionResult(outcome.created(), outcome.created() ? "PENDING" : outcome.status());
    }

    /**
     * Called by the refund state machine inside the transaction that records SUCCEEDED. Does nothing unless
     * INVOICE_CREDIT_AUTO_ISSUE is on. Never throws and never blocks the refund: an ineligible refund
     * (sales invoice not issued yet, goodwill, cancelled order) is simply left for staff.
     */
    public boolean enqueueReturnAutoIfEnabled(long refundId) {
        if (!properties.isCreditAutoIssue()) return false;
        try {
            var ref = jdbc.query("select order_id, refund_key from payment_refunds where id = ?",
                (rs, n) -> new Object[] {rs.getLong(1), rs.getString(2)}, refundId).stream().findFirst();
            if (ref.isEmpty()) return false;
            return createReturn((Long) ref.get()[0], (String) ref.get()[1], "AUTO", null).created();
        } catch (RuntimeException exception) {
            log.warn("İade faturası otomatik kuyruğa alınamadı: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Serialises all credit-document creation of one order without taking row locks (safe inside the refund
     * transaction). It is the first lock every creation path takes, so no path can hold a row lock another one
     * needs while waiting for it.
     */
    private void advisoryLock(long orderId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, "invoice_credit:" + orderId);
    }

    Outcome createReturn(long orderId, String refundKey, String source, Long staffId) {
        advisoryLock(orderId);
        RefundHead refund = jdbc.query("""
            select r.id, r.kind, r.status, r.amount, r.merchandise_amount, r.shipping_amount, rq.return_key
            from payment_refunds r left join return_requests rq on rq.id = r.return_request_id
            where r.refund_key = ? and r.order_id = ?
            """, (rs, n) -> new RefundHead(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getString(7)), refundKey, orderId)
            .stream().findFirst().orElse(null);
        if (refund == null) return Outcome.blocked(HttpStatus.NOT_FOUND, "İade kaydı bulunamadı.");
        Optional<String> existing = jdbc.query(
            "select status from invoice_documents where refund_id = ? and kind = 'RETURN'",
            (rs, n) -> rs.getString(1), refund.id()).stream().findFirst();
        if (existing.isPresent()) return Outcome.existing(existing.get());
        if (!"RETURN".equals(refund.kind())) {
            return Outcome.blocked(HttpStatus.CONFLICT,
                "İyi niyet iadesinin satır dağılımı olmadığından iade faturası düzenlenemez.");
        }
        if (!"SUCCEEDED".equals(refund.status())) {
            return Outcome.blocked(HttpStatus.CONFLICT, "İade ödemesi tamamlanmadan iade faturası düzenlenemez.");
        }
        if (hasDocument(orderId, "CANCEL")) {
            return Outcome.blocked(HttpStatus.CONFLICT,
                "Sipariş için iptal belgesi düzenlendi; ayrıca iade faturası düzenlenemez.");
        }
        Sale sale = sale(orderId);
        if (sale == null || !"ISSUED".equals(sale.status())) {
            return Outcome.blocked(HttpStatus.CONFLICT, "İade faturası için önce satış faturası düzenlenmelidir.");
        }
        OrderHead order = order(orderId);
        Map<String, Object> snapshot;
        try {
            snapshot = returnSnapshot(order, refund, sale, refundKey);
        } catch (IllegalStateException exception) {
            return Outcome.blocked(HttpStatus.CONFLICT, exception.getMessage());
        }
        String reason = refund.returnKey() == null ? "İade" : "İade talebi " + refund.returnKey();
        int inserted = jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source,
                requested_by_staff_id, document_key, original_document_id, refund_id, reason, snapshot)
            values (?, ?, 'RETURN', ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            on conflict do nothing
            """, orderId, sale.preparationId(), RETURN_KEY_PREFIX + refundKey, source, staffId,
            "icn_" + UUID.randomUUID(), sale.id(), refund.id(), reason, json.writeValueAsString(snapshot));
        return inserted == 1 ? Outcome.queued() : Outcome.existing("PENDING");
    }

    Outcome createCancellation(long orderId, String source, Long staffId) {
        advisoryLock(orderId);
        Optional<String> existing = jdbc.query(
            "select status from invoice_documents where order_id = ? and kind = 'CANCEL'",
            (rs, n) -> rs.getString(1), orderId).stream().findFirst();
        if (existing.isPresent()) return Outcome.existing(existing.get());
        OrderHead order = order(orderId);
        if (!"CANCELLED".equals(order.status()) && !"CANCELLED".equals(order.fulfilmentStatus())) {
            return Outcome.blocked(HttpStatus.CONFLICT, "Yalnız iptal edilmiş siparişin faturası iptal belgesiyle iptal edilebilir.");
        }
        Sale sale = sale(orderId);
        if (sale == null || !"ISSUED".equals(sale.status())) {
            return Outcome.blocked(HttpStatus.CONFLICT, "İptal belgesi için düzenlenmiş bir satış faturası gerekir.");
        }
        if (hasDocument(orderId, "RETURN")) {
            return Outcome.blocked(HttpStatus.CONFLICT, "Bu sipariş için iade faturası var; iptal belgesi düzenlenemez.");
        }
        Map<String, Object> snapshot = cancelSnapshot(order, sale);
        int inserted = jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source,
                requested_by_staff_id, document_key, original_document_id, reason, snapshot)
            values (?, ?, 'CANCEL', ?, ?, ?, ?, ?, ?, ?::jsonb)
            on conflict do nothing
            """, orderId, sale.preparationId(), CANCEL_KEY_PREFIX + order.key(), source, staffId,
            "icx_" + UUID.randomUUID(), sale.id(), CANCEL_REASON, json.writeValueAsString(snapshot));
        return inserted == 1 ? Outcome.queued() : Outcome.existing("PENDING");
    }

    private boolean hasDocument(long orderId, String kind) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from invoice_documents where order_id = ? and kind = ?)", Boolean.class, orderId, kind));
    }

    private Sale sale(long orderId) {
        return jdbc.query("""
            select id, preparation_id, status, provider_document_id, document_number
            from invoice_documents where order_id = ? and kind = 'SALE'
            """, (rs, n) -> new Sale(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5)),
            orderId).stream().findFirst().orElse(null);
    }

    private OrderHead order(long orderId) {
        return jdbc.query("""
            select id, order_key, status, fulfilment_status, currency, shipping_gross, net_total, vat_total, grand_total
            from commerce_orders where id = ?
            """, (rs, n) -> new OrderHead(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9)),
            orderId).stream().findFirst().orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
    }

    private String documentKeyOfRefund(String refundKey) {
        return jdbc.queryForObject("""
            select d.document_key from invoice_documents d join payment_refunds r on r.id = d.refund_id
            where r.refund_key = ? and d.kind = 'RETURN'
            """, String.class, refundKey);
    }

    private String documentKeyOfOrderCancel(long orderId) {
        return jdbc.queryForObject("select document_key from invoice_documents where order_id = ? and kind = 'CANCEL'",
            String.class, orderId);
    }

    // ---- snapshots ---------------------------------------------------------

    private record LineRow(
        int lineNo, String sku, String name, BigDecimal quantity, BigDecimal unitGross, BigDecimal vatRate,
        BigDecimal amount, BigDecimal lineGross, BigDecimal lineNet, BigDecimal lineVat, BigDecimal priorAmount,
        String saleUnit, BigDecimal packageQuantity
    ) {}

    /** Net share of a cumulative refunded gross amount; exact at the full line amount. */
    static BigDecimal cumulativeNet(BigDecimal cumulative, BigDecimal lineGross, BigDecimal lineNet) {
        if (lineGross.signum() <= 0) return cumulative;
        if (cumulative.compareTo(lineGross) >= 0) return lineNet;
        return cumulative.multiply(lineNet).divide(lineGross, 2, RoundingMode.HALF_UP);
    }

    private Map<String, Object> returnSnapshot(OrderHead order, RefundHead refund, Sale sale, String refundKey) {
        List<LineRow> rows = jdbc.query("""
            select rl.line_no, l.sku_code, l.product_name, rl.quantity, l.unit_gross, l.vat_rate, rl.amount,
                   l.gross, l.net, l.vat, l.sale_unit, l.package_quantity,
                   coalesce((select sum(x.amount) from payment_refund_lines x join payment_refunds p on p.id = x.refund_id
                              where x.order_id = rl.order_id and x.line_no = rl.line_no
                                and p.status = 'SUCCEEDED' and p.id < rl.refund_id), 0) as prior_amount
            from payment_refund_lines rl
            join commerce_order_lines l on l.order_id = rl.order_id and l.line_no = rl.line_no
            where rl.refund_id = ? order by rl.line_no
            """, (rs, n) -> new LineRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9),
                rs.getBigDecimal(10), rs.getBigDecimal(13), rs.getString(11), rs.getBigDecimal(12)), refund.id());
        BigDecimal merchandise = ZERO;
        BigDecimal net = ZERO;
        BigDecimal vat = ZERO;
        List<Map<String, Object>> lines = new ArrayList<>();
        for (LineRow row : rows) {
            BigDecimal lineNet = cumulativeNet(row.priorAmount().add(row.amount()), row.lineGross(), row.lineNet())
                .subtract(cumulativeNet(row.priorAmount(), row.lineGross(), row.lineNet()));
            BigDecimal lineVat = row.amount().subtract(lineNet);
            if (lineVat.signum() < 0) {
                lineNet = row.amount();
                lineVat = ZERO;
            }
            merchandise = merchandise.add(row.amount());
            net = net.add(lineNet);
            vat = vat.add(lineVat);
            lines.add(line(row.lineNo(), row.sku(), row.name(), row.quantity(), row.unitGross(), row.vatRate(),
                row.amount(), lineNet, lineVat, row.saleUnit(), row.packageQuantity()));
        }
        if (merchandise.compareTo(refund.merchandise()) != 0) {
            throw new IllegalStateException("İade satır tutarları toplamla uyuşmuyor; iade faturası düzenlenemez.");
        }
        Map<String, Object> shipping = null;
        if (refund.shipping().signum() > 0) {
            if (order.shippingGross().signum() <= 0 || refund.shipping().compareTo(order.shippingGross()) > 0) {
                throw new IllegalStateException("İade kargo tutarı siparişle uyuşmuyor; iade faturası düzenlenemez.");
            }
            BigDecimal[] orderShipping = orderShippingTax(order);
            BigDecimal shipNet = refund.shipping().compareTo(order.shippingGross()) == 0
                ? orderShipping[0]
                : refund.shipping().multiply(orderShipping[0]).divide(order.shippingGross(), 2, RoundingMode.HALF_UP);
            shipping = shipping(refund.shipping(), shipNet);
            net = net.add(shipNet);
            vat = vat.add(refund.shipping().subtract(shipNet));
        }
        BigDecimal gross = merchandise.add(refund.shipping());
        if (gross.compareTo(refund.amount()) != 0 || rows.isEmpty() && shipping == null) {
            throw new IllegalStateException("İade tutarı satırlarla uyuşmuyor; iade faturası düzenlenemez.");
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("version", 1);
        snapshot.put("kind", "RETURN");
        snapshot.put("currency", order.currency());
        snapshot.put("refundKey", refundKey);
        snapshot.put("returnKey", refund.returnKey());
        snapshot.put("originalDocumentNumber", sale.number());
        snapshot.put("lines", lines);
        snapshot.put("shipping", shipping);
        snapshot.put("totals", totals(net, vat, gross));
        return snapshot;
    }

    private Map<String, Object> cancelSnapshot(OrderHead order, Sale sale) {
        List<Map<String, Object>> lines = new ArrayList<>();
        jdbc.query("""
            select line_no, sku_code, product_name, quantity, unit_gross, vat_rate, gross, net, vat, sale_unit, package_quantity
            from commerce_order_lines where order_id = ? order by line_no
            """, rs -> {
                lines.add(line(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getBigDecimal(5),
                    rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9),
                    rs.getString(10), rs.getBigDecimal(11)));
            }, order.id());
        Map<String, Object> shipping = null;
        if (order.shippingGross().signum() > 0) {
            shipping = shipping(order.shippingGross(), orderShippingTax(order)[0]);
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("version", 1);
        snapshot.put("kind", "CANCEL");
        snapshot.put("currency", order.currency());
        snapshot.put("originalDocumentNumber", sale.number());
        snapshot.put("lines", lines);
        snapshot.put("shipping", shipping);
        snapshot.put("totals", totals(order.netTotal(), order.vatTotal(), order.grandTotal()));
        return snapshot;
    }

    /** Net and vat of the shipping charge as invoiced: order totals minus the sum of the product lines. */
    private BigDecimal[] orderShippingTax(OrderHead order) {
        BigDecimal[] sums = jdbc.query("select coalesce(sum(net), 0), coalesce(sum(vat), 0) from commerce_order_lines where order_id = ?",
            (rs, n) -> new BigDecimal[] {rs.getBigDecimal(1), rs.getBigDecimal(2)}, order.id()).getFirst();
        return new BigDecimal[] {order.netTotal().subtract(sums[0]), order.vatTotal().subtract(sums[1])};
    }

    private static Map<String, Object> line(
        int lineNo, String sku, String name, BigDecimal quantity, BigDecimal unitGross, BigDecimal vatRate,
        BigDecimal gross, BigDecimal net, BigDecimal vat, String saleUnit, BigDecimal packageQuantity
    ) {
        // Amounts are strings: a snapshot must round-trip exactly, never through floating point.
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("lineNo", lineNo);
        line.put("skuCode", sku);
        line.put("productName", name);
        line.put("quantity", quantity.stripTrailingZeros().toPlainString());
        line.put("unitGross", unitGross.toPlainString());
        line.put("vatRate", vatRate.toPlainString());
        line.put("gross", gross.toPlainString());
        line.put("net", net.toPlainString());
        line.put("vat", vat.toPlainString());
        line.put("saleUnit", saleUnit);
        line.put("packageQuantity", packageQuantity == null ? null : packageQuantity.toPlainString());
        return line;
    }

    private static Map<String, Object> shipping(BigDecimal gross, BigDecimal net) {
        BigDecimal vat = gross.subtract(net);
        BigDecimal rate = net.signum() > 0 ? vat.multiply(HUNDRED).divide(net, 2, RoundingMode.HALF_UP) : ZERO;
        // The order does not store the shipping vat rate, only the split amounts; a kuruş of rounding in the
        // split must not turn 20 % into 20.01 % on a legal document, so a rate within 0.10 of a whole % snaps to it.
        BigDecimal whole = rate.setScale(0, RoundingMode.HALF_UP).setScale(2);
        if (rate.subtract(whole).abs().compareTo(new BigDecimal("0.10")) <= 0) rate = whole;
        Map<String, Object> shipping = new LinkedHashMap<>();
        shipping.put("gross", gross.toPlainString());
        shipping.put("net", net.toPlainString());
        shipping.put("vat", vat.toPlainString());
        shipping.put("vatRate", rate.toPlainString());
        return shipping;
    }

    private static Map<String, Object> totals(BigDecimal net, BigDecimal vat, BigDecimal gross) {
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("net", net.toPlainString());
        totals.put("vat", vat.toPlainString());
        totals.put("gross", gross.toPlainString());
        return totals;
    }

    // ---- retry -------------------------------------------------------------

    /** "Yeniden dene" for a FAILED/DEAD/REJECTED (or waiting PENDING) credit document. */
    @Transactional
    public ActionResult retry(long staffId, String documentKey) {
        if (!gateway.enabled()) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Fatura sağlayıcısı yapılandırılmadı; yeniden denenemez.");
        }
        record Locked(long id, String status, int attempts, boolean due) {}
        Locked doc = jdbc.query("""
            select id, status, attempts, next_attempt_at <= now() as due
            from invoice_documents where document_key = ? and kind in ('RETURN', 'CANCEL') for update
            """, (rs, n) -> new Locked(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4)), documentKey)
            .stream().findFirst()
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Belge bulunamadı."));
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
        audit.record(staffId, "INVOICE_CREDIT_RETRY", TARGET, documentKey,
            Map.of("previousStatus", doc.status(), "previousAttempts", doc.attempts()));
        return new ActionResult(true, "PENDING");
    }

    // ---- admin overview ----------------------------------------------------

    public record CreditRow(
        String kind, String orderKey, String reference, BigDecimal amount, String currency, OffsetDateTime createdAt,
        String documentKey, String documentStatus, String documentNumber, String ettn, String originalDocumentNumber,
        String errorClass, String errorCode, Integer attempts, OffsetDateTime nextAttemptAt, OffsetDateTime issuedAt,
        String triggerSource, boolean canIssue, String blockedReason
    ) {}

    public record CreditOverview(
        boolean providerConfigured, boolean issuanceEnabled, boolean autoIssue, String message, List<CreditRow> items
    ) {}

    /**
     * Credit documents plus the work that could still produce one: successful return refunds and cancelled
     * orders with an issued sales invoice that have no document yet. No personal data is returned.
     */
    @Transactional(readOnly = true)
    public CreditOverview overview(int limit) {
        int max = Math.max(1, Math.min(limit, 200));
        String documentColumns = """
                   d.document_key, d.status as document_status, d.document_number, d.ettn::text as ettn,
                   d.error_class, d.error_code, d.attempts, d.next_attempt_at, d.issued_at, d.trigger_source,
                   sale.status as sale_status, sale.document_number as original_number
            """;
        List<CreditRow> rows = new ArrayList<>(jdbc.query("""
            select o.order_key, r.refund_key as reference, r.amount, r.currency, r.created_at,
                   exists(select 1 from invoice_documents c where c.order_id = o.id and c.kind = 'CANCEL') as other_exists,
            """ + documentColumns + """
            from payment_refunds r join commerce_orders o on o.id = r.order_id
                 left join invoice_documents d on d.refund_id = r.id and d.kind = 'RETURN'
                 left join invoice_documents sale on sale.order_id = o.id and sale.kind = 'SALE'
            where r.kind = 'RETURN' and r.status = 'SUCCEEDED'
            order by r.id desc limit ?
            """, (rs, n) -> row("RETURN", rs, rs.getBoolean("other_exists")), max));
        rows.addAll(jdbc.query("""
            select o.order_key, o.order_key as reference, o.grand_total as amount, o.currency, o.updated_at as created_at,
                   exists(select 1 from invoice_documents c where c.order_id = o.id and c.kind = 'RETURN') as other_exists,
            """ + documentColumns + """
            from commerce_orders o
                 join invoice_documents sale on sale.order_id = o.id and sale.kind = 'SALE'
                 left join invoice_documents d on d.order_id = o.id and d.kind = 'CANCEL'
            where (o.status = 'CANCELLED' or o.fulfilment_status = 'CANCELLED')
              and (d.id is not null or sale.status in ('ISSUED', 'CANCELLED'))
            order by o.id desc limit ?
            """, (rs, n) -> row("CANCEL", rs, rs.getBoolean("other_exists")), max));
        rows.sort(Comparator.comparing(CreditRow::createdAt, Comparator.nullsLast(Comparator.reverseOrder())));
        List<CreditRow> items = rows.size() > max ? rows.subList(0, max) : rows;
        boolean enabled = gateway.enabled();
        return new CreditOverview(enabled, enabled, properties.isCreditAutoIssue(), enabled
            ? "Fatura sağlayıcısı etkin. İade faturası ve iptal belgesi isteği kuyruğa alınır; belge işçi tarafından düzenlenir."
            : "E-fatura/e-arşiv entegratörü bağlanmadı. İade faturası ve iptal belgesi düzenlenmez.", items);
    }

    private CreditRow row(String kind, java.sql.ResultSet rs, boolean otherKindExists) throws java.sql.SQLException {
        String documentStatus = rs.getString("document_status");
        String saleStatus = rs.getString("sale_status");
        boolean cancel = "CANCEL".equals(kind);
        String blocked = null;
        if (documentStatus == null) {
            if (otherKindExists) {
                blocked = cancel ? "Bu sipariş için iade faturası var; iptal belgesi düzenlenemez."
                    : "Sipariş için iptal belgesi düzenlendi; ayrıca iade faturası düzenlenemez.";
            } else if (!"ISSUED".equals(saleStatus)) {
                blocked = cancel ? "İptal belgesi için düzenlenmiş bir satış faturası gerekir."
                    : "İade faturası için önce satış faturası düzenlenmelidir.";
            }
        }
        return new CreditRow(kind, rs.getString("order_key"), rs.getString("reference"), rs.getBigDecimal("amount"),
            rs.getString("currency"), rs.getObject("created_at", OffsetDateTime.class), rs.getString("document_key"),
            documentStatus, rs.getString("document_number"), rs.getString("ettn"), rs.getString("original_number"),
            rs.getString("error_class"), rs.getString("error_code"), (Integer) rs.getObject("attempts"),
            rs.getObject("next_attempt_at", OffsetDateTime.class), rs.getObject("issued_at", OffsetDateTime.class),
            rs.getString("trigger_source"), documentStatus == null && blocked == null, blocked);
    }

    // ---- downloads ---------------------------------------------------------

    private record CreditRef(DocRef ref, String kind) {}

    private Optional<CreditRef> creditRef(String documentKey, String orderKey, Long accountId) {
        StringBuilder sql = new StringBuilder("""
            select d.id, d.status, d.provider_document_id, d.document_number, d.kind
            from invoice_documents d join commerce_orders o on o.id = d.order_id
            where d.document_key = ? and d.kind in ('RETURN', 'CANCEL')
            """);
        List<Object> args = new ArrayList<>(List.of(documentKey));
        if (orderKey != null) {
            sql.append(" and o.order_key = ?");
            args.add(orderKey);
        }
        if (accountId != null) {
            sql.append(" and o.account_id = ?");
            args.add(accountId);
        }
        return jdbc.query(sql.toString(), (rs, n) -> new CreditRef(
            new DocRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), rs.getString(5)), args.toArray())
            .stream().findFirst();
    }

    private static String filePrefix(String kind) {
        return "CANCEL".equals(kind) ? "iptal-belgesi-" : "iade-faturasi-";
    }

    /** Staff download (ADMIN/MANAGEMENT/SUPPORT enforced by the controller); every access is audited. */
    public FileContent downloadForStaff(long staffId, String documentKey, DocumentFormat format) {
        CreditRef credit = creditRef(documentKey, null, null)
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Belge bulunamadı."));
        if (!"ISSUED".equals(credit.ref().status())) {
            throw new InvoiceException(HttpStatus.CONFLICT, "Belge henüz düzenlenmedi.");
        }
        FileContent content = documents.fileOrFetch(credit.ref(), format, filePrefix(credit.kind()));
        audit.record(staffId, "INVOICE_CREDIT_DOCUMENT_DOWNLOADED", TARGET, documentKey,
            Map.of("format", format.name(), "kind", credit.kind(), "documentNumber", credit.ref().number()));
        return content;
    }

    /**
     * Customer download of their own credit document PDF. Ownership and order are part of the query, so
     * another customer's (or an unknown) document is indistinguishable from "no document".
     */
    public FileContent downloadForCustomer(long accountId, String orderKey, String documentKey) {
        if (!gateway.enabled()) throw new InvoiceException(HttpStatus.NOT_FOUND, "Belge bulunamadı.");
        CreditRef credit = creditRef(documentKey, orderKey, accountId)
            .filter(c -> "ISSUED".equals(c.ref().status()))
            .orElseThrow(() -> new InvoiceException(HttpStatus.NOT_FOUND, "Belge bulunamadı."));
        return documents.fileOrFetch(credit.ref(), DocumentFormat.PDF, filePrefix(credit.kind()));
    }

    // ---- customer view -----------------------------------------------------

    public record CustomerCredit(
        String documentKey, String kind, String title, String status, BigDecimal amount, String currency,
        OffsetDateTime issuedAt, boolean documentAvailable, String message
    ) {}

    /** The customer's own credit documents of one order. Internal references, numbers and errors are not exposed. */
    @Transactional(readOnly = true)
    public List<CustomerCredit> customerCredits(long orderId) {
        boolean enabled = gateway.enabled();
        return jdbc.query("""
            select d.document_key, d.kind, d.status, d.issued_at, o.currency, (d.snapshot->'totals'->>'gross')::numeric as amount,
                   exists(select 1 from invoice_document_files f where f.document_id = d.id and f.format = 'PDF') as has_pdf
            from invoice_documents d join commerce_orders o on o.id = d.order_id
            where d.order_id = ? and d.kind in ('RETURN', 'CANCEL') order by d.id
            """, (rs, n) -> {
                String kind = rs.getString("kind");
                boolean issued = "ISSUED".equals(rs.getString("status"));
                boolean cancel = "CANCEL".equals(kind);
                String title = cancel ? "Fatura iptal belgesi" : "İade faturası";
                boolean available = issued && enabled && rs.getBoolean("has_pdf");
                String message = issued
                    ? (cancel ? "Faturanız iptal edildi. İptal belgesini aşağıdan indirebilirsiniz."
                        : "İade faturanız düzenlendi. Aşağıdan indirebilirsiniz.")
                    : List.of("REJECTED", "DEAD").contains(rs.getString("status"))
                        ? "Belgenin düzenlenmesi için ekibimiz inceleme yapıyor."
                        : (cancel ? "İptal belgeniz hazırlanıyor." : "İade faturanız hazırlanıyor.");
                return new CustomerCredit(rs.getString("document_key"), kind, title, issued ? "ISSUED" : "PREPARING",
                    rs.getBigDecimal("amount"), rs.getString("currency"), rs.getObject("issued_at", OffsetDateTime.class),
                    available, message);
            }, orderId);
    }
}
