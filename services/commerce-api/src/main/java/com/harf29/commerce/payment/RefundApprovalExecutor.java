package com.harf29.commerce.payment;

import com.harf29.commerce.approval.ApprovalExecutor;
import com.harf29.commerce.approval.ApprovalService;
import com.harf29.commerce.approval.ApprovalService.ApprovalView;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Connects the approval workflow to refunds: approval releases the refund, rejection/expiry fails it. */
@Component
public class RefundApprovalExecutor implements ApprovalExecutor {
    private final JdbcTemplate jdbc;
    private final RefundExecutionService execution;

    public RefundApprovalExecutor(JdbcTemplate jdbc, RefundExecutionService execution) {
        this.jdbc = jdbc;
        this.execution = execution;
    }

    @Override
    public String type() {
        return ApprovalService.TYPE_REFUND;
    }

    @Override
    public Map<String, Object> onApproved(ApprovalView approval, long approverId) {
        int updated = jdbc.update("""
            update payment_refunds
               set status = 'REQUESTED', approved_by_staff_id = ?, next_attempt_at = now(),
                   updated_at = now(), version = version + 1
             where refund_key = ? and status = 'PENDING_APPROVAL'
            """, approverId, approval.subjectRef());
        if (updated != 1) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "İade artık onay beklemiyor.");
        }
        return Map.of("refundKey", approval.subjectRef());
    }

    @Override
    public void onRejected(ApprovalView approval, long deciderId, String note) {
        close(approval, "APPROVAL_REJECTED", "Onay reddedildi.");
    }

    @Override
    public void onExpired(ApprovalView approval) {
        close(approval, "APPROVAL_EXPIRED", "Onay süresi doldu.");
    }

    @Override
    public void afterApproved(ApprovalView approval) {
        execution.submit(approval.subjectRef());
    }

    private void close(ApprovalView approval, String code, String message) {
        jdbc.update("""
            update payment_refunds
               set status = 'FAILED', failure_code = ?, failure_message = ?, completed_at = now(),
                   updated_at = now(), version = version + 1
             where refund_key = ? and status = 'PENDING_APPROVAL'
            """, code, message, approval.subjectRef());
    }
}
