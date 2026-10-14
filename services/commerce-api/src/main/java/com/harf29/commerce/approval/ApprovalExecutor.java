package com.harf29.commerce.approval;

import java.util.Map;

/**
 * Applies the outcome of one approval type. All methods run inside the transaction that records
 * the decision: if {@link #onApproved} throws, the decision is rolled back and the request stays
 * PENDING. Implementations must not call external services here (queue the work instead).
 */
public interface ApprovalExecutor {
    String type();

    /** Returns an optional one-time result shown to the approver (never stored or logged). */
    Map<String, Object> onApproved(ApprovalService.ApprovalView approval, long approverId);

    void onRejected(ApprovalService.ApprovalView approval, long deciderId, String note);

    void onExpired(ApprovalService.ApprovalView approval);

    /**
     * Called after the approval decision has committed, outside any transaction. This is the place
     * for work that must not run inside the decision transaction (for example calling a provider).
     * Failures here are logged and never undo the decision.
     */
    default void afterApproved(ApprovalService.ApprovalView approval) {}
}
