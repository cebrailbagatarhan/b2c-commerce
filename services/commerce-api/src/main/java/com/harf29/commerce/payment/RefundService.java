package com.harf29.commerce.payment;

import com.harf29.commerce.approval.ApprovalProperties;
import com.harf29.commerce.approval.ApprovalService;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Refund requests: allocation, caps, idempotency and approval routing. Authorization is checked
 * here (not only on the controller). The order row is locked for the whole computation, so two
 * concurrent requests can never both pass the "total refunded <= captured amount" check.
 *
 * <p>Nothing in this class changes stock: a received return is a physical fact, the stock
 * re-entry is reconciled with Netsis separately (decision still open).
 */
@Service
public class RefundService {
    static final Set<String> STAFF_ROLES = Set.of("ADMIN", "MANAGEMENT", "SUPPORT");
    static final Set<String> RETRY_ROLES = Set.of("ADMIN", "MANAGEMENT");
    public static final Set<String> GOODWILL_REASONS = Set.of(
        "DELAYED_DELIVERY", "SERVICE_RECOVERY", "PRICE_ADJUSTMENT", "OTHER"
    );
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{8,80}");
    private static final String ACTIVE = "(r.status <> 'FAILED' or r.needs_attention)";

    private final JdbcTemplate jdbc;
    private final RefundExecutionService execution;
    private final ApprovalService approvals;
    private final ApprovalProperties approvalProperties;
    private final StaffAuditRepository audit;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public RefundService(
        JdbcTemplate jdbc,
        RefundExecutionService execution,
        ApprovalService approvals,
        ApprovalProperties approvalProperties,
        StaffAuditRepository audit,
        PlatformTransactionManager transactionManager
    ) {
        this.jdbc = jdbc;
        this.execution = execution;
        this.approvals = approvals;
        this.approvalProperties = approvalProperties;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    // ---- reads ----------------------------------------------------------------------------

    public ReturnRefundContext returnContext(StaffPrincipal staff, String returnKey, boolean includeShipping) {
        requireRole(staff, STAFF_ROLES);
        return readTx.execute(status -> {
            ReturnRef ref = returnRef(returnKey);
            OrderState order = loadOrder(ref.orderId(), false);
            ReturnState ret = loadReturn(ref, order);
            String blocked = blockReason(order, ref.status());
            Plan plan = null;
            if (blocked == null) {
                try {
                    plan = plan(order, ret, null, includeShipping);
                } catch (ResponseStatusException exception) {
                    blocked = exception.getReason();
                }
            }
            List<BreakdownLine> lines = new ArrayList<>();
            for (ReturnLine rl : ret.lines().values()) {
                LineState ls = order.lines().get(rl.lineNo());
                BigDecimal qty = rl.quantity().subtract(rl.refundedQuantity())
                    .min(ls.quantity().subtract(ls.priorQuantity())).max(BigDecimal.ZERO);
                BigDecimal amount = qty.signum() > 0
                    ? RefundAllocator.lineAmount(ls.gross(), ls.quantity(), ls.priorQuantity(), ls.priorAmount(), qty)
                    : BigDecimal.ZERO.setScale(2);
                lines.add(new BreakdownLine(rl.lineNo(), ls.name(), ls.sku(), ls.quantity(), ls.gross(),
                    rl.quantity(), rl.refundedQuantity(), qty, amount));
            }
            BigDecimal total = plan == null ? BigDecimal.ZERO.setScale(2) : plan.total();
            BigDecimal remaining = order.remainingCap();
            return new ReturnRefundContext(
                returnKey, order.orderKey(), ref.status(), blocked == null, blocked,
                execution.providerEnabled(), order.currency(), order.captured(), order.refunded(), remaining,
                order.shippingGross(), order.shippingRefunded(), includeShipping,
                plan == null ? BigDecimal.ZERO.setScale(2) : plan.merchandise(),
                plan == null ? BigDecimal.ZERO.setScale(2) : plan.shipping(), total,
                total.compareTo(remaining) > 0,
                requiresApproval(total), approvalProperties.getRefundThreshold(),
                lines, views("r.return_request_id = ?", ref.id())
            );
        });
    }

    public OrderRefunds orderRefunds(StaffPrincipal staff, String orderKey) {
        requireRole(staff, STAFF_ROLES);
        return readTx.execute(status -> {
            long orderId = jdbc.query("select id from commerce_orders where order_key = ?",
                (rs, n) -> rs.getLong(1), orderKey).stream().findFirst().orElseThrow(RefundService::notFound);
            OrderState order = loadOrder(orderId, false);
            return new OrderRefunds(
                orderKey, order.currency(), order.captured(), order.refunded(), order.remainingCap(),
                execution.providerEnabled(), approvalProperties.getRefundThreshold(),
                views("r.order_id = ?", orderId)
            );
        });
    }

    public RefundView get(StaffPrincipal staff, String refundKey) {
        requireRole(staff, STAFF_ROLES);
        return readTx.execute(status -> views("r.refund_key = ?", refundKey).stream().findFirst()
            .orElseThrow(RefundService::notFound));
    }

    // ---- requests -------------------------------------------------------------------------

    public RefundView requestForReturn(StaffPrincipal staff, String returnKey, ReturnRefundInput input) {
        requireRole(staff, STAFF_ROLES);
        if (input == null) throw bad("İade bilgileri gerekli.");
        String key = key(input.idempotencyKey());
        String note = text(input.note(), 500, false);
        boolean includeShipping = Boolean.TRUE.equals(input.includeShipping());
        Map<Integer, BigDecimal> selected = selection(input.lines());
        String fingerprint = fingerprint("RETURN", returnKey, selected == null ? "ALL" : selected.toString(),
            Boolean.toString(includeShipping));
        Created created = inTx(() -> tx.execute(status -> {
            ReturnRef ref = returnRef(returnKey);
            OrderState order = loadOrder(ref.orderId(), true);
            RefundView replay = replay(key, fingerprint);
            if (replay != null) return new Created(replay, false);
            ReturnState ret = loadReturn(ref, order);
            String blocked = blockReason(order, ref.status());
            if (blocked != null) throw conflict(blocked);
            Plan plan = plan(order, ret, selected, includeShipping);
            String reason = note.isEmpty() ? "İade talebi " + returnKey : note;
            return insert(staff, "RETURN", key, fingerprint, order, ref.id(), reason, plan, null);
        }));
        return finish(created);
    }

    public RefundView requestGoodwill(StaffPrincipal staff, String orderKey, GoodwillInput input) {
        requireRole(staff, STAFF_ROLES);
        if (input == null) throw bad("İade bilgileri gerekli.");
        String key = key(input.idempotencyKey());
        BigDecimal amount = input.amount();
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2 && amount.stripTrailingZeros().scale() > 2) {
            throw bad("Tutar sıfırdan büyük olmalı ve en fazla iki ondalık içermelidir.");
        }
        amount = amount.setScale(2, java.math.RoundingMode.UNNECESSARY);
        String reasonCode = Objects.toString(input.reasonCode(), "");
        if (!GOODWILL_REASONS.contains(reasonCode)) throw bad("İyi niyet iadesi nedeni seçin.");
        String reason = text(input.reason(), 500, true);
        BigDecimal finalAmount = amount;
        String fingerprint = fingerprint("GOODWILL", orderKey, amount.toPlainString(), reasonCode, reason);
        Created created = inTx(() -> tx.execute(status -> {
            long orderId = jdbc.query("select id from commerce_orders where order_key = ?",
                (rs, n) -> rs.getLong(1), orderKey).stream().findFirst().orElseThrow(RefundService::notFound);
            OrderState order = loadOrder(orderId, true);
            RefundView replay = replay(key, fingerprint);
            if (replay != null) return new Created(replay, false);
            String blocked = blockReason(order, null);
            if (blocked != null) throw conflict(blocked);
            Plan plan = new Plan(List.of(), finalAmount, BigDecimal.ZERO.setScale(2));
            return insert(staff, "GOODWILL", key, fingerprint, order, null, reason, plan, reasonCode);
        }));
        return finish(created);
    }

    private RefundView finish(Created created) {
        RefundView view = created.view();
        if ("REQUESTED".equals(view.status())) {
            // Outside the request transaction: the provider call never holds a connection or lock.
            execution.submit(view.refundKey());
        }
        return readTx.execute(status -> views("r.refund_key = ?", view.refundKey()).getFirst());
    }

    private <T> T inTx(java.util.function.Supplier<T> body) {
        try {
            return body.get();
        } catch (DuplicateKeyException exception) {
            throw conflict("Bu istek anahtarı veya kargo iadesi için başka bir kayıt zaten var.");
        }
    }

    private RefundView replay(String idempotencyKey, String fingerprint) {
        var existing = jdbc.query("select refund_key, fingerprint from payment_refunds where idempotency_key = ?",
            (rs, n) -> new String[] {rs.getString(1), rs.getString(2)}, idempotencyKey);
        if (existing.isEmpty()) return null;
        if (!existing.getFirst()[1].equals(fingerprint)) {
            throw conflict("Bu istek anahtarı farklı bir iade için kullanılmış.");
        }
        return views("r.refund_key = ?", existing.getFirst()[0]).getFirst();
    }

    /** Runs inside the request transaction with the order row locked. */
    private Created insert(
        StaffPrincipal staff, String kind, String idempotencyKey, String fingerprint, OrderState order,
        Long returnId, String reason, Plan plan, String goodwillReasonCode
    ) {
        if (!execution.providerEnabled()) throw conflict("İade ödemesi sağlayıcısı kapalı; iade ödemesi yapılamaz.");
        BigDecimal total = plan.total();
        if (total.signum() <= 0) throw bad("İade edilecek tutar yok.");
        if (total.compareTo(order.remainingCap()) > 0) {
            throw conflict("İade toplamı tahsil edilen tutarı aşamaz. Kalan iade edilebilir tutar: "
                + order.remainingCap().toPlainString() + " " + order.currency());
        }
        boolean approval = "GOODWILL".equals(kind) || requiresApproval(total);
        String refundKey = "rf_" + UUID.randomUUID();
        jdbc.update("""
            insert into payment_refunds(refund_key, idempotency_key, fingerprint, kind, order_id, return_request_id,
                payment_attempt_id, amount, merchandise_amount, shipping_amount, currency, reason, status,
                requested_by_staff_id)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, refundKey, idempotencyKey, fingerprint, kind, order.orderId(), returnId, order.attemptId(), total,
            plan.merchandise(), plan.shipping(), order.currency(), reason,
            approval ? "PENDING_APPROVAL" : "REQUESTED", staff.staffId());
        for (PlanLine line : plan.lines()) {
            jdbc.update("insert into payment_refund_lines(refund_id, order_id, line_no, quantity, amount) "
                    + "values ((select id from payment_refunds where refund_key = ?), ?, ?, ?, ?)",
                refundKey, order.orderId(), line.lineNo(), line.quantity(), line.amount());
        }
        String approvalKey = null;
        if (approval) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("refundKey", refundKey);
            payload.put("orderKey", order.orderKey());
            payload.put("kind", kind);
            payload.put("merchandiseAmount", plan.merchandise().toPlainString());
            payload.put("shippingAmount", plan.shipping().toPlainString());
            if (returnId != null) {
                payload.put("returnKey", jdbc.queryForObject(
                    "select return_key from return_requests where id = ?", String.class, returnId));
            }
            if (goodwillReasonCode != null) payload.put("reasonCode", goodwillReasonCode);
            payload.put("threshold", approvalProperties.getRefundThreshold().toPlainString());
            approvalKey = approvals.request(ApprovalService.TYPE_REFUND, refundKey, payload, total,
                order.currency(), staff.staffId()).approval().approvalKey();
            jdbc.update("update payment_refunds set approval_key = ? where refund_key = ?", approvalKey, refundKey);
        }
        if (returnId != null) {
            jdbc.update("""
                insert into return_request_events(request_id, status, actor_type, message)
                select id, status, 'STAFF', 'İade ödemeniz işleme alındı.' from return_requests where id = ?
                """, returnId);
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("kind", kind);
        meta.put("order", order.orderKey());
        meta.put("amount", total.toPlainString());
        meta.put("status", approval ? "PENDING_APPROVAL" : "REQUESTED");
        if (approvalKey != null) meta.put("approval", approvalKey);
        audit.record(staff.staffId(), "REFUND_REQUEST", "REFUND", refundKey, meta);
        return new Created(views("r.refund_key = ?", refundKey).getFirst(), true);
    }

    public RefundView retry(StaffPrincipal staff, String refundKey) {
        requireRole(staff, RETRY_ROLES);
        tx.executeWithoutResult(status -> {
            var row = jdbc.query("select status, needs_attention from payment_refunds where refund_key = ? for update",
                (rs, n) -> new Object[] {rs.getString(1), rs.getBoolean(2)}, refundKey)
                .stream().findFirst().orElseThrow(RefundService::notFound);
            String current = (String) row[0];
            if (!Set.of("REQUESTED", "SUBMITTED").contains(current)) {
                throw conflict("Yalnız bekleyen veya sağlayıcıya gönderilmiş iade yeniden denenebilir.");
            }
            jdbc.update("""
                update payment_refunds
                   set needs_attention = false, attention_reason = null, attempts = 0, next_attempt_at = now(),
                       locked_at = null, updated_at = now()
                 where refund_key = ?
                """, refundKey);
            audit.record(staff.staffId(), "REFUND_RETRY", "REFUND", refundKey, Map.of("statusBefore", current));
        });
        execution.submit(refundKey);
        return readTx.execute(status -> views("r.refund_key = ?", refundKey).getFirst());
    }

    // ---- planning -------------------------------------------------------------------------

    /** {@code selected == null} means every remaining returned unit. */
    private Plan plan(OrderState order, ReturnState ret, Map<Integer, BigDecimal> selected, boolean includeShipping) {
        List<PlanLine> lines = new ArrayList<>();
        BigDecimal merchandise = BigDecimal.ZERO;
        if (selected != null) {
            for (var entry : selected.entrySet()) {
                if (!ret.lines().containsKey(entry.getKey())) throw bad("Ürün bu iade talebinde yok.");
            }
        }
        for (ReturnLine rl : ret.lines().values()) {
            LineState ls = order.lines().get(rl.lineNo());
            BigDecimal returnRemaining = rl.quantity().subtract(rl.refundedQuantity());
            BigDecimal orderRemaining = ls.quantity().subtract(ls.priorQuantity());
            BigDecimal qty;
            if (selected == null) {
                qty = returnRemaining.min(orderRemaining);
            } else {
                qty = selected.getOrDefault(rl.lineNo(), BigDecimal.ZERO);
                if (qty.compareTo(returnRemaining) > 0 || qty.compareTo(orderRemaining) > 0) {
                    throw conflict("Seçilen adet, iade edilebilir adedi aşıyor.");
                }
            }
            if (qty.signum() <= 0) continue;
            BigDecimal amount = RefundAllocator.lineAmount(
                ls.gross(), ls.quantity(), ls.priorQuantity(), ls.priorAmount(), qty);
            lines.add(new PlanLine(rl.lineNo(), qty, amount));
            merchandise = merchandise.add(amount);
        }
        BigDecimal shipping = BigDecimal.ZERO.setScale(2);
        if (includeShipping) {
            if (order.shippingGross().signum() <= 0) throw bad("Siparişte iade edilecek kargo ücreti yok.");
            if (order.shippingRefunded()) throw conflict("Kargo ücreti daha önce iade edildi veya iade sürecinde.");
            shipping = order.shippingGross();
        }
        return new Plan(lines, merchandise.setScale(2), shipping);
    }

    private boolean requiresApproval(BigDecimal total) {
        return total.compareTo(approvalProperties.getRefundThreshold()) > 0;
    }

    private static String blockReason(OrderState order, String returnStatus) {
        if (!"PAID".equals(order.status())) return "Yalnız ödenmiş sipariş için iade ödemesi yapılabilir.";
        if (order.attemptId() == null || order.captureReference() == null) {
            return "Siparişin doğrulanmış tahsilatı bulunamadı.";
        }
        if (returnStatus != null && !Set.of("APPROVED", "RECEIVED").contains(returnStatus)) {
            return "İade ödemesi için talebin onaylanmış veya teslim alınmış olması gerekir.";
        }
        if (order.remainingCap().signum() <= 0) return "Tahsil edilen tutarın tamamı iade edildi.";
        return null;
    }

    // ---- loading --------------------------------------------------------------------------

    private ReturnRef returnRef(String returnKey) {
        return jdbc.query("select id, order_id, status from return_requests where return_key = ?",
            (rs, n) -> new ReturnRef(rs.getLong(1), rs.getLong(2), rs.getString(3)), returnKey)
            .stream().findFirst().orElseThrow(RefundService::notFound);
    }

    private OrderState loadOrder(long orderId, boolean lock) {
        var head = jdbc.query("select order_key, status, currency, shipping_gross, grand_total from commerce_orders where id = ?"
                + (lock ? " for update" : ""),
            (rs, n) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                rs.getBigDecimal(5)}, orderId).stream().findFirst().orElseThrow(RefundService::notFound);
        var attempt = jdbc.query("""
            select id, amount, capture_reference from payment_attempts
             where order_id = ? and status in ('CAPTURED', 'LATE_CAPTURED') order by attempt_no limit 1
            """, (rs, n) -> new Object[] {rs.getLong(1), rs.getBigDecimal(2), rs.getString(3)}, orderId)
            .stream().findFirst().orElse(null);
        BigDecimal grand = (BigDecimal) head[4];
        BigDecimal captured = attempt == null ? BigDecimal.ZERO.setScale(2)
            : ((BigDecimal) attempt[1]).min(grand).setScale(2);
        BigDecimal refunded = jdbc.queryForObject(
            "select coalesce(sum(r.amount), 0) from payment_refunds r where r.order_id = ? and " + ACTIVE,
            BigDecimal.class, orderId).setScale(2);
        boolean shippingRefunded = Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from payment_refunds r where r.order_id = ? and r.shipping_amount > 0 and " + ACTIVE + ")",
            Boolean.class, orderId));
        Map<Integer, LineState> lines = new TreeMap<>();
        jdbc.query("""
            select l.line_no, l.product_name, l.sku_code, l.quantity, l.gross,
                   coalesce((select sum(rl.quantity) from payment_refund_lines rl join payment_refunds r on r.id = rl.refund_id
                              where rl.order_id = l.order_id and rl.line_no = l.line_no and %1$s), 0) as prior_quantity,
                   coalesce((select sum(rl.amount) from payment_refund_lines rl join payment_refunds r on r.id = rl.refund_id
                              where rl.order_id = l.order_id and rl.line_no = l.line_no and %1$s), 0) as prior_amount
              from commerce_order_lines l where l.order_id = ? order by l.line_no
            """.formatted(ACTIVE), (rs, n) -> {
                lines.put(rs.getInt(1), new LineState(rs.getInt(1), rs.getString(2), rs.getString(3),
                    rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7)));
                return null;
            }, orderId);
        return new OrderState(orderId, (String) head[0], (String) head[1], (String) head[2],
            ((BigDecimal) head[3]).setScale(2), captured, refunded, shippingRefunded,
            attempt == null ? null : (Long) attempt[0], attempt == null ? null : (String) attempt[2], lines);
    }

    private ReturnState loadReturn(ReturnRef ref, OrderState order) {
        Map<Integer, ReturnLine> lines = new TreeMap<>();
        jdbc.query("""
            select rl.line_no, rl.quantity,
                   coalesce((select sum(x.quantity) from payment_refund_lines x join payment_refunds r on r.id = x.refund_id
                              where r.return_request_id = rl.request_id and x.line_no = rl.line_no and %s), 0)
              from return_request_lines rl where rl.request_id = ? order by rl.line_no
            """.formatted(ACTIVE), (rs, n) -> {
                if (order.lines().containsKey(rs.getInt(1))) {
                    lines.put(rs.getInt(1), new ReturnLine(rs.getInt(1), rs.getBigDecimal(2), rs.getBigDecimal(3)));
                }
                return null;
            }, ref.id());
        return new ReturnState(lines);
    }

    List<RefundView> views(String where, Object arg) {
        List<RefundView> views = jdbc.query("""
            select r.id, r.refund_key, r.kind, r.status, r.amount, r.merchandise_amount, r.shipping_amount, r.currency,
                   r.reason, r.failure_code, r.failure_message, r.needs_attention, r.attention_reason, r.attempts,
                   r.approval_key, r.version, r.created_at, r.completed_at, o.order_key, rq.return_key,
                   rb.email as requested_by, ab.email as approved_by
              from payment_refunds r
              join commerce_orders o on o.id = r.order_id
              left join return_requests rq on rq.id = r.return_request_id
              left join staff_accounts rb on rb.id = r.requested_by_staff_id
              left join staff_accounts ab on ab.id = r.approved_by_staff_id
             where %s order by r.id desc
            """.formatted(where), (rs, n) -> new RefundView(
            rs.getString("refund_key"), rs.getString("kind"), rs.getString("status"), rs.getBigDecimal("amount"),
            rs.getBigDecimal("merchandise_amount"), rs.getBigDecimal("shipping_amount"), rs.getString("currency"),
            rs.getString("reason"), rs.getString("order_key"), rs.getString("return_key"),
            rs.getString("failure_code"), rs.getString("failure_message"), rs.getBoolean("needs_attention"),
            rs.getString("attention_reason"), rs.getInt("attempts"), rs.getString("approval_key"),
            rs.getString("requested_by"), rs.getString("approved_by"), rs.getInt("version"),
            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("completed_at", OffsetDateTime.class),
            new ArrayList<>()), arg);
        List<RefundView> result = new ArrayList<>();
        for (RefundView view : views) {
            List<RefundLineView> lines = jdbc.query("""
                select l.line_no, l.product_name, l.sku_code, rl.quantity, rl.amount
                  from payment_refund_lines rl
                  join payment_refunds r on r.id = rl.refund_id
                  join commerce_order_lines l on l.order_id = rl.order_id and l.line_no = rl.line_no
                 where r.refund_key = ? order by l.line_no
                """, (rs, n) -> new RefundLineView(rs.getInt(1), rs.getString(2), rs.getString(3),
                rs.getBigDecimal(4), rs.getBigDecimal(5)), view.refundKey());
            result.add(view.withLines(lines));
        }
        return result;
    }

    // ---- helpers --------------------------------------------------------------------------

    private static Map<Integer, BigDecimal> selection(List<LineInput> input) {
        if (input == null || input.isEmpty()) return null;
        if (input.size() > 100) throw bad("En fazla 100 ürün satırı seçilebilir.");
        Map<Integer, BigDecimal> selected = new TreeMap<>();
        for (LineInput line : input) {
            if (line == null || line.lineNo() < 1 || line.quantity() == null || line.quantity().signum() <= 0
                || line.quantity().stripTrailingZeros().scale() > 3) {
                throw bad("İade miktarı geçersiz.");
            }
            if (selected.put(line.lineNo(), line.quantity().stripTrailingZeros()) != null) {
                throw bad("Aynı ürün satırı tekrar seçilemez.");
            }
        }
        return selected;
    }

    private static String key(String value) {
        if (value == null || !KEY.matcher(value).matches()) {
            throw bad("İstek anahtarı 8-80 karakter olmalı (harf, rakam, . _ : -).");
        }
        return value;
    }

    private static String text(String value, int max, boolean required) {
        String text = value == null ? "" : value.trim();
        if (required && text.length() < 3) throw bad("Açıklama gerekir (en az 3 karakter).");
        if (text.length() > max) throw bad("Açıklama en fazla " + max + " karakter olabilir.");
        return text;
    }

    private static void requireRole(StaffPrincipal staff, Set<String> allowed) {
        if (staff == null || staff.roles().stream().noneMatch(allowed::contains)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bu işlem için yetkiniz yok.");
        }
    }

    static String fingerprint(String... parts) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Kayıt bulunamadı.");
    }

    // ---- types ----------------------------------------------------------------------------

    private record ReturnRef(long id, long orderId, String status) {}

    private record LineState(
        int lineNo, String name, String sku, BigDecimal quantity, BigDecimal gross,
        BigDecimal priorQuantity, BigDecimal priorAmount
    ) {}

    private record OrderState(
        long orderId, String orderKey, String status, String currency, BigDecimal shippingGross,
        BigDecimal captured, BigDecimal refunded, boolean shippingRefunded, Long attemptId,
        String captureReference, Map<Integer, LineState> lines
    ) {
        BigDecimal remainingCap() {
            return captured.subtract(refunded).max(BigDecimal.ZERO).setScale(2);
        }
    }

    private record ReturnLine(int lineNo, BigDecimal quantity, BigDecimal refundedQuantity) {}

    private record ReturnState(Map<Integer, ReturnLine> lines) {}

    private record PlanLine(int lineNo, BigDecimal quantity, BigDecimal amount) {}

    private record Plan(List<PlanLine> lines, BigDecimal merchandise, BigDecimal shipping) {
        BigDecimal total() {
            return merchandise.add(shipping).setScale(2);
        }
    }

    private record Created(RefundView view, boolean created) {}

    public record LineInput(int lineNo, BigDecimal quantity) {}

    public record ReturnRefundInput(String idempotencyKey, Boolean includeShipping, String note, List<LineInput> lines) {}

    public record GoodwillInput(String idempotencyKey, BigDecimal amount, String reasonCode, String reason) {}

    public record RefundLineView(int lineNo, String productName, String skuCode, BigDecimal quantity, BigDecimal amount) {}

    public record RefundView(
        String refundKey, String kind, String status, BigDecimal amount, BigDecimal merchandiseAmount,
        BigDecimal shippingAmount, String currency, String reason, String orderKey, String returnKey,
        String failureCode, String failureMessage, boolean needsAttention, String attentionReason, int attempts,
        String approvalKey, String requestedBy, String approvedBy, int version, OffsetDateTime createdAt,
        OffsetDateTime completedAt, List<RefundLineView> lines
    ) {
        RefundView withLines(List<RefundLineView> value) {
            return new RefundView(refundKey, kind, status, amount, merchandiseAmount, shippingAmount, currency,
                reason, orderKey, returnKey, failureCode, failureMessage, needsAttention, attentionReason, attempts,
                approvalKey, requestedBy, approvedBy, version, createdAt, completedAt, value);
        }
    }

    public record BreakdownLine(
        int lineNo, String productName, String skuCode, BigDecimal orderedQuantity, BigDecimal lineGross,
        BigDecimal returnQuantity, BigDecimal refundedQuantity, BigDecimal remainingQuantity,
        BigDecimal refundableAmount
    ) {}

    public record ReturnRefundContext(
        String returnKey, String orderKey, String returnStatus, boolean eligible, String message,
        boolean providerEnabled, String currency, BigDecimal capturedAmount, BigDecimal refundedAmount,
        BigDecimal remainingCap, BigDecimal shippingGross, boolean shippingRefunded, boolean includeShipping,
        BigDecimal merchandiseTotal, BigDecimal shippingTotal, BigDecimal total, boolean exceedsCap,
        boolean requiresApproval, BigDecimal approvalThreshold, List<BreakdownLine> lines, List<RefundView> refunds
    ) {}

    public record OrderRefunds(
        String orderKey, String currency, BigDecimal capturedAmount, BigDecimal refundedAmount,
        BigDecimal remainingCap, boolean providerEnabled, BigDecimal approvalThreshold, List<RefundView> refunds
    ) {}
}
