package com.harf29.commerce.approval;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/approvals")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
public class ApprovalAdminController {
    private final ApprovalService service;

    public ApprovalAdminController(ApprovalService service) {
        this.service = service;
    }

    public record DecisionInput(Integer version, String note) {}

    @GetMapping
    public ApprovalService.Page list(
        @RequestParam(defaultValue = "PENDING") String status,
        @RequestParam(defaultValue = "0") int page
    ) {
        return service.list(status, page);
    }

    @GetMapping("/{approvalKey}")
    public ApprovalService.ApprovalView get(@PathVariable String approvalKey) {
        return service.get(approvalKey);
    }

    /** The one-time {@code result} (for example a temporary password) is shown to the approver only. */
    @PostMapping("/{approvalKey}/approve")
    public ApprovalService.Decision approve(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String approvalKey,
        @RequestBody DecisionInput input
    ) {
        return service.approve(approvalKey, input.version(), staff, input.note());
    }

    @PostMapping("/{approvalKey}/reject")
    public ApprovalService.Decision reject(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String approvalKey,
        @RequestBody DecisionInput input
    ) {
        return service.reject(approvalKey, input.version(), staff, input.note());
    }
}
