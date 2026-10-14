package com.harf29.commerce.payment;

import com.harf29.commerce.order.PaymentAttemptRepository;
import com.harf29.commerce.order.PaymentAttemptRepository.PaymentAttempt;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.payment.PaymentEventRepository.EventView;
import com.harf29.commerce.payment.PaymentGateway.NormalizedPaymentEvent;
import com.harf29.commerce.payment.PaymentGateway.ProviderPaymentState;
import com.harf29.commerce.payment.PaymentGateway.ProviderStatus;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentReconciliationAdminService {
    static final String ACTION_RETRY = "PAYMENT_RECONCILIATION_RETRY";
    static final String ACTION_RESOLVE = "PAYMENT_RECONCILIATION_RESOLVE";
    static final String TARGET = "PAYMENT_RECONCILIATION";

    private final JdbcTemplate jdbc;
    private final PaymentGateway gateway;
    private final PaymentAttemptRepository attempts;
    private final PaymentEventRepository events;
    private final PaymentWebhookService pipeline;
    private final StaffAuditRepository audit;
    private final OrderHistoryRepository history;

    public PaymentReconciliationAdminService(
        JdbcTemplate jdbc,
        PaymentGateway gateway,
        PaymentAttemptRepository attempts,
        PaymentEventRepository events,
        PaymentWebhookService pipeline,
        StaffAuditRepository audit,
        OrderHistoryRepository history
    ) {
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.attempts = attempts;
        this.events = events;
        this.pipeline = pipeline;
        this.audit = audit;
        this.history = history;
    }

    private static final String LIST_SQL = """
        select * from (
            select o.order_key, o.status as order_status, o.grand_total, o.currency,
                   a.attempt_key, a.status as attempt_status, a.provider,
                   j.id as job_id, j.reason, j.status as job_status, j.attempts as job_attempts,
                   j.last_error, j.created_at as opened_at, j.resolved_at
            from payment_reconciliation_jobs j
            join commerce_orders o on o.id = j.order_id
            join payment_attempts a on a.id = j.payment_attempt_id
            where (:state = 'all'
                   or (:state = 'open' and j.status <> 'DONE')
                   or (:state = 'resolved' and j.status = 'DONE'))
            union all
            select o.order_key, o.status, o.grand_total, o.currency,
                   a.attempt_key, a.status, a.provider,
                   null, 'PAYMENT_REVIEW_WITHOUT_JOB', null, 0,
                   null, o.updated_at, null
            from commerce_orders o
            join payment_attempts a on a.order_id = o.id
                and a.attempt_no = (select max(attempt_no) from payment_attempts where order_id = o.id)
            where o.status = 'PAYMENT_REVIEW'
              and :state in ('open', 'all')
              and not exists (select 1 from payment_reconciliation_jobs x where x.order_id = o.id)
        ) q
        order by opened_at desc, order_key
        limit :limit offset :offset
        """;

    @Transactional(readOnly = true)
    public Page list(String state, int page, int size) {
        String normalized = state == null ? "open" : state.toLowerCase(java.util.Locale.ROOT);
        if (!Set.of("open", "resolved", "all").contains(normalized)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Geçersiz durum filtresi.");
        }
        int safeSize = Math.min(100, Math.max(1, size));
        int safePage = Math.max(0, page);
        var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc);
        var params = new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
            .addValue("state", normalized)
            .addValue("limit", safeSize + 1)
            .addValue("offset", (long) safePage * safeSize);
        List<Item> rows = named.query(LIST_SQL, params, (rs, n) -> new Item(
            rs.getString("order_key"),
            rs.getString("order_status"),
            rs.getBigDecimal("grand_total"),
            rs.getString("currency"),
            rs.getString("attempt_key"),
            rs.getString("attempt_status"),
            rs.getString("provider"),
            (Long) rs.getObject("job_id"),
            rs.getString("reason"),
            rs.getString("job_status"),
            rs.getInt("job_attempts"),
            rs.getString("last_error"),
            rs.getObject("opened_at", OffsetDateTime.class),
            rs.getObject("resolved_at", OffsetDateTime.class)
        ));
        boolean hasNext = rows.size() > safeSize;
        return new Page(hasNext ? rows.subList(0, safeSize) : rows, safePage, safeSize, hasNext);
    }

    @Transactional(readOnly = true)
    public Detail detail(String orderKey) {
        Map<String, Object> order = jdbc.query("""
            select id, order_key, status, currency, grand_total, reservation_expires_at, paid_at, created_at
            from commerce_orders where order_key = ?
            """, (rs, n) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("orderKey", rs.getString("order_key"));
            m.put("status", rs.getString("status"));
            m.put("currency", rs.getString("currency"));
            m.put("grandTotal", rs.getBigDecimal("grand_total"));
            m.put("reservationExpiresAt", rs.getObject("reservation_expires_at", OffsetDateTime.class));
            m.put("paidAt", rs.getObject("paid_at", OffsetDateTime.class));
            m.put("createdAt", rs.getObject("created_at", OffsetDateTime.class));
            return m;
        }, orderKey).stream().findFirst()
            .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        long orderId = (Long) order.get("id");
        order.remove("id");

        List<AttemptView> attemptViews = attempts.listByOrder(orderId).stream()
            .map(a -> new AttemptView(
                a.attemptKey(), a.attemptNo(), a.provider(), a.status(), a.amount(), a.currency(),
                a.captureReference(), a.failureCode(), a.createdAt(), a.updatedAt()
            )).toList();
        List<JobView> jobs = jdbc.query("""
            select j.id, a.attempt_key, j.reason, j.status, j.attempts, j.last_error, j.created_at,
                   j.resolved_at, j.resolution_note
            from payment_reconciliation_jobs j
            join payment_attempts a on a.id = j.payment_attempt_id
            where j.order_id = ?
            order by j.id
            """, (rs, n) -> new JobView(
            rs.getLong("id"), rs.getString("attempt_key"), rs.getString("reason"), rs.getString("status"),
            rs.getInt("attempts"), rs.getString("last_error"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("resolved_at", OffsetDateTime.class),
            rs.getString("resolution_note")
        ), orderId);
        return new Detail(order, attemptViews, jobs, events.listForOrder(orderKey));
    }

    /** Re-queries the provider for the latest attempt and feeds the result through the normal pipeline. */
    public RetryResult retry(long staffId, String orderKey) {
        if (!gateway.enabled()) {
            throw new PaymentException(HttpStatus.CONFLICT, DisabledPaymentGateway.MESSAGE);
        }
        long orderId = orderId(orderKey);
        PaymentAttempt attempt = attempts.listByOrder(orderId).stream()
            .filter(a -> gateway.providerId().equals(a.provider()) && a.providerAttemptId() != null)
            .reduce((first, second) -> second)
            .orElseThrow(() -> new PaymentException(
                HttpStatus.CONFLICT, "Sağlayıcıda başlatılmış bir ödeme denemesi yok."
            ));

        ProviderPaymentState state;
        try {
            state = gateway.queryStatus(attempt.providerAttemptId());
        } catch (PaymentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new PaymentException(HttpStatus.BAD_GATEWAY, "Sağlayıcı durumu sorgulanamadı.");
        }

        String outcome;
        String orderStatus = null;
        if (state.status() == ProviderStatus.PENDING || state.status() == ProviderStatus.NOT_FOUND) {
            outcome = state.status() == ProviderStatus.PENDING ? "PROVIDER_PENDING" : "PROVIDER_NOT_FOUND";
        } else {
            PaymentGateway.EventStatus status = PaymentGateway.EventStatus.valueOf(state.status().name());
            String reference = state.providerPaymentReference() == null
                ? attempt.attemptKey() : state.providerPaymentReference();
            NormalizedPaymentEvent event = new NormalizedPaymentEvent(
                "requery:" + attempt.attemptKey() + ":" + status + ":" + reference,
                reference,
                orderKey,
                attempt.attemptKey(),
                state.amount() == null ? BigDecimal.ZERO : state.amount(),
                state.currency() == null ? attempt.currency() : state.currency(),
                status
            );
            var result = pipeline.process(
                event, "ADMIN_REQUERY", PaymentWebhookService.sha256(event.providerEventId())
            );
            outcome = result.outcome();
            orderStatus = result.orderStatus();
        }
        touchJobs(attempt.id(), "Sağlayıcı durumu: " + state.status() + " / sonuç: " + outcome);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("attemptKey", attempt.attemptKey());
        metadata.put("providerStatus", state.status().name());
        metadata.put("outcome", outcome);
        audit.record(staffId, ACTION_RETRY, TARGET, orderKey, metadata);
        return new RetryResult(state.status().name(), outcome, currentStatus(orderId, orderStatus));
    }

    @Transactional
    public ResolveResult resolve(long staffId, String orderKey, String note) {
        String trimmed = note == null ? "" : note.trim();
        if (trimmed.length() < 5) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Çözüm notu en az 5 karakter olmalıdır.");
        }
        if (trimmed.length() > 1000) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Çözüm notu en fazla 1000 karakter olabilir.");
        }
        long orderId = orderId(orderKey);
        jdbc.queryForObject("select id from commerce_orders where id = ? for update", Long.class, orderId);
        int resolved = jdbc.update("""
            update payment_reconciliation_jobs
            set status = 'DONE', locked_at = null, last_error = null,
                resolved_at = now(), resolved_by_staff_id = ?, resolution_note = ?, updated_at = now()
            where order_id = ? and status <> 'DONE'
            """, staffId, trimmed, orderId);
        if (resolved == 0) {
            String status = jdbc.queryForObject(
                "select status from commerce_orders where id = ?", String.class, orderId
            );
            boolean anyJob = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from payment_reconciliation_jobs where order_id = ?)", Boolean.class, orderId
            ));
            if (!"PAYMENT_REVIEW".equals(status) || anyJob) {
                throw new PaymentException(HttpStatus.CONFLICT, "Çözülecek açık bir uzlaştırma kaydı yok.");
            }
            PaymentAttempt latest = attempts.findByOrder(orderId)
                .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT, "Ödeme denemesi bulunamadı."));
            jdbc.update("""
                insert into payment_reconciliation_jobs(
                    order_id, payment_attempt_id, reason, status, resolved_at,
                    resolved_by_staff_id, resolution_note
                )
                values (?, ?, 'MANUAL_REVIEW', 'DONE', now(), ?, ?)
                on conflict (payment_attempt_id, reason) do nothing
                """, orderId, latest.id(), staffId, trimmed);
            resolved = 1;
        }
        history.addEvent(
            orderId, "PAYMENT_REVIEW_RESOLVED", "STAFF",
            "Ödeme uzlaştırması operasyon tarafından çözüldü.", "{}"
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("resolvedJobs", resolved);
        metadata.put("note", trimmed);
        audit.record(staffId, ACTION_RESOLVE, TARGET, orderKey, metadata);
        return new ResolveResult(resolved);
    }

    private long orderId(String orderKey) {
        return jdbc.query("select id from commerce_orders where order_key = ?", (rs, n) -> rs.getLong(1), orderKey)
            .stream().findFirst()
            .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
    }

    private String currentStatus(long orderId, String fallback) {
        List<String> status = jdbc.query(
            "select status from commerce_orders where id = ?", (rs, n) -> rs.getString(1), orderId
        );
        return status.isEmpty() ? fallback : status.get(0);
    }

    private void touchJobs(long attemptId, String note) {
        jdbc.update("""
            update payment_reconciliation_jobs
            set attempts = attempts + 1, last_error = ?, updated_at = now()
            where payment_attempt_id = ? and status <> 'DONE'
            """, note, attemptId);
    }

    public record Item(
        String orderKey, String orderStatus, BigDecimal grandTotal, String currency,
        String attemptKey, String attemptStatus, String provider,
        Long jobId, String reason, String jobStatus, int jobAttempts, String lastError,
        OffsetDateTime openedAt, OffsetDateTime resolvedAt
    ) {}

    public record Page(List<Item> items, int page, int size, boolean hasNext) {}

    public record AttemptView(
        String attemptKey, int attemptNo, String provider, String status, BigDecimal amount,
        String currency, String captureReference, String failureCode,
        OffsetDateTime createdAt, OffsetDateTime updatedAt
    ) {}

    public record JobView(
        long id, String attemptKey, String reason, String status, int attempts, String lastError,
        OffsetDateTime createdAt, OffsetDateTime resolvedAt, String resolutionNote
    ) {}

    public record Detail(
        Map<String, Object> order, List<AttemptView> attempts, List<JobView> jobs, List<EventView> events
    ) {}

    public record RetryResult(String providerStatus, String outcome, String orderStatus) {}

    public record ResolveResult(int resolvedJobs) {}
}
