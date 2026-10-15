package com.harf29.commerce.staff;

import com.harf29.commerce.approval.ApprovalExecutor;
import com.harf29.commerce.approval.ApprovalService;
import com.harf29.commerce.approval.ApprovalService.ApprovalView;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Executes approved staff actions (only created when {@code approval.staff-actions-enabled=true}).
 * Both run inside the approval decision transaction, so a stale or invalid request is rolled back
 * and stays PENDING for the approver to reject.
 */
public final class StaffApprovalExecutors {
    private StaffApprovalExecutors() {}

    @Component
    public static class PasswordReset implements ApprovalExecutor {
        private final StaffAdminService service;

        public PasswordReset(StaffAdminService service) {
            this.service = service;
        }

        @Override
        public String type() {
            return ApprovalService.TYPE_STAFF_PASSWORD_RESET;
        }

        @Override
        public Map<String, Object> onApproved(ApprovalView approval, long approverId) {
            long staffId = ((Number) approval.payload().get("staffId")).longValue();
            var result = service.applyApprovedPasswordReset(approverId, staffId, approval.approvalKey());
            // One-time value for the approver; it is neither stored nor audited.
            return Map.of("staffId", staffId, "temporaryPassword", result.temporaryPassword());
        }

        @Override
        public void onRejected(ApprovalView approval, long deciderId, String note) {}

        @Override
        public void onExpired(ApprovalView approval) {}
    }

    @Component
    public static class RoleEscalation implements ApprovalExecutor {
        private final StaffAdminService service;

        public RoleEscalation(StaffAdminService service) {
            this.service = service;
        }

        @Override
        public String type() {
            return ApprovalService.TYPE_STAFF_ROLE_ESCALATION;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<String, Object> onApproved(ApprovalView approval, long approverId) {
            Map<String, Object> p = approval.payload();
            long staffId = ((Number) p.get("staffId")).longValue();
            service.applyApprovedRoleEscalation(approverId, staffId, (Collection<String>) p.get("rolesBefore"),
                (Collection<String>) p.get("rolesAfter"), ((Number) p.get("version")).longValue(),
                approval.approvalKey());
            return Map.of("staffId", staffId, "roles", (List<String>) p.get("rolesAfter"));
        }

        @Override
        public void onRejected(ApprovalView approval, long deciderId, String note) {}

        @Override
        public void onExpired(ApprovalView approval) {}
    }

    @Component
    public static class TwoFactorReset implements ApprovalExecutor {
        private final StaffAdminService service;

        public TwoFactorReset(StaffAdminService service) {
            this.service = service;
        }

        @Override
        public String type() {
            return ApprovalService.TYPE_STAFF_TWO_FACTOR_RESET;
        }

        @Override
        public Map<String, Object> onApproved(ApprovalView approval, long approverId) {
            long staffId = ((Number) approval.payload().get("staffId")).longValue();
            service.applyApprovedTwoFactorReset(approverId, staffId, approval.approvalKey());
            return Map.of("staffId", staffId);
        }

        @Override
        public void onRejected(ApprovalView approval, long deciderId, String note) {}

        @Override
        public void onExpired(ApprovalView approval) {}
    }
}
