package com.harf29.commerce.payment;

import com.harf29.commerce.invoicing.InvoiceCreditService;
import com.harf29.commerce.payment.PaymentGateway.NormalizedRefundEvent;
import com.harf29.commerce.payment.PaymentGateway.ProviderRefundState;
import com.harf29.commerce.payment.PaymentGateway.RefundOutcome;
import com.harf29.commerce.payment.PaymentGateway.RefundResult;
import com.harf29.commerce.payment.PaymentGateway.RefundTimeoutException;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drives a refund from REQUESTED to a final state.
 *
 * <p>Why synchronous-after-commit plus a worker: the provider call happens strictly outside any
 * database transaction (a claim transaction commits first, the call runs with no connection held,
 * a second transaction records the result), so a slow provider never holds row locks and a crash
 * between the steps leaves a visible SUBMITTED row. The request path submits immediately for a
 * fast answer; {@link RefundWorker} retries, recovers unknown outcomes and polls PENDING refunds.
 *
 * <p>Exactly-once towards the provider relies on the stable idempotency key (the refund key):
 * after a timeout, a lost lease or a crash the provider is queried by that key before any resend.
 * Nothing here logs amounts together with identities, payloads or secrets.
 */
@Service
public class RefundExecutionService {
    private static final Logger log = LoggerFactory.getLogger(RefundExecutionService.class);

    static final String PREDICATE_ACTIVE = "(status <> 'FAILED' or needs_attention)";

    private final JdbcTemplate jdbc;
    private final PaymentGateway gateway;
    private final PaymentEventRepository events;
    private final PaymentProperties properties;
    private final StaffAuditRepository audit;
    private final InvoiceCreditService creditDocuments;
    private final TransactionTemplate tx;

    public RefundExecutionService(
        JdbcTemplate jdbc,
        PaymentGateway gateway,
        PaymentEventRepository events,
        PaymentProperties properties,
        StaffAuditRepository audit,
        InvoiceCreditService creditDocuments,
        PlatformTransactionManager transactionManager
    ) {
        this.creditDocuments = creditDocuments;
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.events = events;
        this.properties = properties;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean providerEnabled() {
        return gateway.enabled();
    }

    // ---- submission -----------------------------------------------------------------------

    /** Submits one refund now if it is due. Safe to call repeatedly and concurrently. */
    public void submit(String refundKey) {
        if (!gateway.enabled()) return;
        Claimed claimed = tx.execute(status -> claim(refundKey));
        if (claimed != null) process(claimed);
    }

    /** Worker entry: processes up to one batch of due refunds; returns how many were claimed. */
    public int runDue() {
        if (!gateway.enabled()) return 0;
        int limit = Math.max(1, Math.min(properties.getRefund().getBatchSize(), 100));
        int done = 0;
        for (int i = 0; i < limit; i++) {
            Claimed claimed = tx.execute(status -> claim(null));
            if (claimed == null) break;
            process(claimed);
            done++;
        }
        return done;
    }

    private Claimed claim(String refundKey) {
        int lease = Math.max(30, properties.getRefund().getLeaseSeconds());
        List<Claimed> rows = jdbc.query("""
            with candidate as (
                select id, status as previous_status
                  from payment_refunds
                 where (status = 'REQUESTED' or status = 'SUBMITTED')
                   and not needs_attention
                   and (next_attempt_at is null or next_attempt_at <= now())
                   and (cast(? as varchar) is null or refund_key = ?)
                 order by coalesce(next_attempt_at, created_at), id
                 for update skip locked
                 limit 1
            )
            update payment_refunds r
               set status = 'SUBMITTED',
                   attempts = r.attempts + 1,
                   provider = ?,
                   locked_at = now(),
                   next_attempt_at = now() + (? * interval '1 second'),
                   submitted_at = coalesce(r.submitted_at, now()),
                   updated_at = now(),
                   version = r.version + 1
              from candidate
             where r.id = candidate.id
            returning r.id, r.refund_key, r.order_id, r.payment_attempt_id, r.amount, r.currency,
                      r.attempts, candidate.previous_status
            """, (rs, n) -> new Claimed(
            rs.getLong("id"), rs.getString("refund_key"), rs.getLong("order_id"),
            (Long) rs.getObject("payment_attempt_id"), rs.getBigDecimal("amount"), rs.getString("currency"),
            rs.getInt("attempts"), "SUBMITTED".equals(rs.getString("previous_status"))
        ), refundKey, refundKey, gateway.providerId(), lease);
        return rows.stream().findFirst().orElse(null);
    }

    private void process(Claimed claimed) {
        try {
            if (claimed.outcomeUnknown()) {
                // A previous attempt may have reached the provider: look before sending again.
                ProviderRefundState state = gateway.queryRefund(claimed.refundKey());
                switch (state.status()) {
                    case SUCCEEDED -> {
                        finishFromProvider(claimed, RefundOutcome.SUCCEEDED, state.providerRefundReference(),
                            state.amount(), state.currency(), null, "QUERY");
                        return;
                    }
                    case FAILED -> {
                        finishFromProvider(claimed, RefundOutcome.FAILED, state.providerRefundReference(),
                            state.amount(), state.currency(), state.failureCode(), "QUERY");
                        return;
                    }
                    case PENDING -> {
                        schedulePoll(claimed);
                        return;
                    }
                    case NOT_FOUND -> { /* never reached the provider: safe to send */ }
                }
            }
            String captureReference = captureReference(claimed.paymentAttemptId());
            if (captureReference == null) {
                failDefinitively(claimed, "NO_CAPTURE_REFERENCE", "Tahsilat referansı bulunamadı.");
                return;
            }
            RefundResult result = gateway.refund(
                captureReference, claimed.amount(), claimed.currency(), claimed.refundKey()
            );
            if (result == null || result.outcome() == null) {
                scheduleRetry(claimed, "EMPTY_PROVIDER_RESPONSE");
                return;
            }
            switch (result.outcome()) {
                case SUCCEEDED -> finishFromProvider(claimed, RefundOutcome.SUCCEEDED,
                    result.providerRefundReference(), claimed.amount(), claimed.currency(), null, "SUBMIT");
                case FAILED -> finishFromProvider(claimed, RefundOutcome.FAILED,
                    result.providerRefundReference(), claimed.amount(), claimed.currency(), result.failureCode(),
                    "SUBMIT");
                case PENDING -> schedulePoll(claimed, result.providerRefundReference());
            }
        } catch (RefundTimeoutException exception) {
            scheduleRetry(claimed, "PROVIDER_TIMEOUT");
        } catch (PaymentException exception) {
            // Provider closed/unavailable by configuration: nothing was sent, give the attempt back.
            tx.executeWithoutResult(status -> jdbc.update("""
                update payment_refunds
                   set status = case when ? > 1 then status else 'REQUESTED' end,
                       attempts = greatest(attempts - 1, 0), locked_at = null, next_attempt_at = null,
                       updated_at = now()
                 where id = ? and status = 'SUBMITTED'
                """, claimed.attempts(), claimed.id()));
        } catch (RuntimeException exception) {
            log.warn("İade gönderimi başarısız (id={}): {}", claimed.id(), exception.getClass().getSimpleName());
            scheduleRetry(claimed, "PROVIDER_ERROR");
        }
    }

    private String captureReference(Long attemptId) {
        if (attemptId == null) return null;
        return jdbc.query("select capture_reference from payment_attempts where id = ?",
            (rs, n) -> rs.getString(1), attemptId).stream().findFirst().orElse(null);
    }

    // ---- results --------------------------------------------------------------------------

    private void finishFromProvider(
        Claimed claimed, RefundOutcome outcome, String reference, BigDecimal amount, String currency,
        String failureCode, String via
    ) {
        if (outcome == RefundOutcome.SUCCEEDED && !matches(claimed.amount(), claimed.currency(), amount, currency)) {
            flag(claimed.id(), "AMOUNT_OR_CURRENCY_MISMATCH");
            return;
        }
        tx.executeWithoutResult(status -> {
            boolean ok = outcome == RefundOutcome.SUCCEEDED;
            int updated = jdbc.update("""
                update payment_refunds
                   set status = ?, provider_refund_reference = coalesce(?, provider_refund_reference),
                       failure_code = ?, failure_message = ?, completed_at = now(), locked_at = null,
                       next_attempt_at = null, updated_at = now(), version = version + 1
                 where id = ? and status = 'SUBMITTED'
                """, ok ? "SUCCEEDED" : "FAILED", reference, ok ? null : limit(failureCode, 120),
                ok ? null : "Sağlayıcı iadeyi reddetti.", claimed.id());
            if (updated > 0) onFinal(claimed.id(), ok, via);
        });
    }

    private void failDefinitively(Claimed claimed, String code, String message) {
        tx.executeWithoutResult(status -> {
            int updated = jdbc.update("""
                update payment_refunds
                   set status = 'FAILED', failure_code = ?, failure_message = ?, completed_at = now(),
                       locked_at = null, next_attempt_at = null, updated_at = now(), version = version + 1
                 where id = ? and status = 'SUBMITTED'
                """, code, message, claimed.id());
            if (updated > 0) onFinal(claimed.id(), false, "LOCAL");
        });
    }

    private void schedulePoll(Claimed claimed) {
        schedulePoll(claimed, null);
    }

    /** Provider accepted the refund but has not decided: poll by idempotency key, webhook may beat us. */
    private void schedulePoll(Claimed claimed, String reference) {
        PaymentProperties.Refund cfg = properties.getRefund();
        boolean exhausted = claimed.attempts() >= Math.max(1, cfg.getMaxAttempts());
        tx.executeWithoutResult(status -> jdbc.update("""
            update payment_refunds
               set provider_refund_reference = coalesce(?, provider_refund_reference),
                   next_attempt_at = now() + (? * interval '1 second'), locked_at = null,
                   needs_attention = needs_attention or ?,
                   attention_reason = case when ? then 'PENDING_TOO_LONG' else attention_reason end,
                   updated_at = now()
             where id = ? and status = 'SUBMITTED'
            """, reference, Math.max(5, cfg.getPendingPollSeconds()), exhausted, exhausted, claimed.id()));
    }

    private void scheduleRetry(Claimed claimed, String code) {
        PaymentProperties.Refund cfg = properties.getRefund();
        boolean exhausted = claimed.attempts() >= Math.max(1, cfg.getMaxAttempts());
        long base = Math.max(1, cfg.getBackoffBaseSeconds());
        long max = Math.max(base, cfg.getBackoffMaxSeconds());
        long delay = Math.min(max, base * (1L << Math.min(20, Math.max(0, claimed.attempts() - 1))));
        tx.executeWithoutResult(status -> jdbc.update("""
            update payment_refunds
               set next_attempt_at = now() + (? * interval '1 second'), locked_at = null,
                   failure_message = ?, needs_attention = needs_attention or ?,
                   attention_reason = case when ? then ? else attention_reason end, updated_at = now()
             where id = ? and status = 'SUBMITTED'
            """, delay, "Son hata: " + code, exhausted, exhausted, "MAX_ATTEMPTS:" + code, claimed.id()));
    }

    private void flag(long refundId, String reason) {
        tx.executeWithoutResult(status -> jdbc.update("""
            update payment_refunds
               set needs_attention = true, attention_reason = ?, locked_at = null, next_attempt_at = null,
                   updated_at = now()
             where id = ?
            """, reason, refundId));
    }

    /** Runs inside the transaction that wrote the final state. */
    private void onFinal(long refundId, boolean succeeded, String via) {
        Map<String, Object> meta = new LinkedHashMap<>();
        var row = jdbc.queryForMap("""
            select r.refund_key, r.kind, r.amount, r.return_request_id, rq.status as return_status
              from payment_refunds r left join return_requests rq on rq.id = r.return_request_id
             where r.id = ?
            """, refundId);
        meta.put("refund", row.get("refund_key"));
        meta.put("kind", row.get("kind"));
        meta.put("amount", ((BigDecimal) row.get("amount")).toPlainString());
        meta.put("via", via);
        audit.record(null, succeeded ? "REFUND_SUCCEEDED" : "REFUND_FAILED", "REFUND",
            (String) row.get("refund_key"), meta);
        // Queues the credit document only when INVOICE_CREDIT_AUTO_ISSUE is on; never fails the refund.
        if (succeeded) creditDocuments.enqueueReturnAutoIfEnabled(refundId);
        if (succeeded && row.get("return_request_id") != null) {
            // Neutral wording only: no provider internals, no amounts.
            jdbc.update("insert into return_request_events(request_id,status,actor_type,message) values(?,?,'STAFF',?)",
                row.get("return_request_id"), row.get("return_status"), "İade ödemeniz tamamlandı.");
        }
    }

    // ---- notifications --------------------------------------------------------------------

    /** Webhook pipeline: dedup row and effect commit in one transaction. */
    public PaymentWebhookService.ProcessResult processNotification(
        String provider, NormalizedRefundEvent event, String payloadHash
    ) {
        String outcome = tx.execute(status -> applyNotification(provider, event, payloadHash));
        return new PaymentWebhookService.ProcessResult(outcome, "DUPLICATE".equals(outcome), null);
    }

    private String applyNotification(String provider, NormalizedRefundEvent event, String payloadHash) {
        if (!events.insertRefundReceived(provider, event, payloadHash)) return "DUPLICATE";
        Optional<RefundRow> found = jdbc.query("""
            select r.id, r.status, r.amount, r.currency, o.order_key
              from payment_refunds r join commerce_orders o on o.id = r.order_id
             where r.refund_key = ? for update of r
            """, (rs, n) -> new RefundRow(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3),
            rs.getString(4), rs.getString(5)), event.idempotencyKey()).stream().findFirst();
        String outcome;
        if (found.isEmpty() || !found.get().orderKey().equals(event.orderKey())) {
            outcome = "IGNORED_UNKNOWN_REFUND";
        } else {
            RefundRow row = found.get();
            boolean succeeded = event.status() == RefundOutcome.SUCCEEDED;
            switch (row.status()) {
                case "SUBMITTED" -> {
                    if (succeeded && !matches(row.amount(), row.currency(), event.amount(), event.currency())) {
                        flagInTx(row.id(), "AMOUNT_OR_CURRENCY_MISMATCH");
                        outcome = "AMOUNT_MISMATCH_ATTENTION";
                    } else {
                        jdbc.update("""
                            update payment_refunds
                               set status = ?, provider_refund_reference = coalesce(?, provider_refund_reference),
                                   failure_code = ?, failure_message = ?, completed_at = now(), locked_at = null,
                                   next_attempt_at = null, updated_at = now(), version = version + 1
                             where id = ?
                            """, succeeded ? "SUCCEEDED" : "FAILED", event.providerRefundReference(),
                            succeeded ? null : "PROVIDER_DECLINED", succeeded ? null : "Sağlayıcı iadeyi reddetti.",
                            row.id());
                        onFinal(row.id(), succeeded, "WEBHOOK");
                        outcome = succeeded ? "REFUND_SUCCEEDED" : "REFUND_FAILED";
                    }
                }
                case "SUCCEEDED" -> {
                    if (succeeded) {
                        outcome = "REFUND_REPLAY";
                    } else {
                        flagInTx(row.id(), "CONFLICTING_PROVIDER_STATE");
                        outcome = "CONFLICT_ATTENTION";
                    }
                }
                case "FAILED" -> {
                    if (succeeded) {
                        flagInTx(row.id(), "LATE_SUCCESS_AFTER_FAILURE");
                        outcome = "CONFLICT_ATTENTION";
                    } else {
                        outcome = "REFUND_REPLAY";
                    }
                }
                default -> {
                    flagInTx(row.id(), "UNEXPECTED_PROVIDER_EVENT");
                    outcome = "UNEXPECTED_ATTENTION";
                }
            }
        }
        events.finish(provider, event.providerEventId(), null, outcome);
        return outcome;
    }

    private void flagInTx(long refundId, String reason) {
        jdbc.update("""
            update payment_refunds
               set needs_attention = true, attention_reason = ?, locked_at = null, next_attempt_at = null,
                   updated_at = now()
             where id = ?
            """, reason, refundId);
    }

    private static boolean matches(BigDecimal expected, String expectedCurrency, BigDecimal actual, String currency) {
        return actual != null && currency != null && expected.compareTo(actual) == 0
            && expectedCurrency.equalsIgnoreCase(currency);
    }

    private static String limit(String value, int max) {
        if (value == null) return "PROVIDER_DECLINED";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record Claimed(
        long id, String refundKey, long orderId, Long paymentAttemptId, BigDecimal amount, String currency,
        int attempts, boolean outcomeUnknown
    ) {}

    private record RefundRow(long id, String status, BigDecimal amount, String currency, String orderKey) {}
}
