package com.harf29.commerce.payment;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RefundAdminController {
    private final RefundService service;

    public RefundAdminController(RefundService service) {
        this.service = service;
    }

    /** Computed refundable breakdown of a return (no side effects). */
    @GetMapping("/api/v1/admin/returns/{returnKey}/refund")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public RefundService.ReturnRefundContext returnRefund(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String returnKey,
        @RequestParam(defaultValue = "false") boolean includeShipping
    ) {
        return service.returnContext(staff, returnKey, includeShipping);
    }

    @PostMapping("/api/v1/admin/returns/{returnKey}/refund")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public RefundService.RefundView requestReturnRefund(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String returnKey,
        @RequestBody RefundService.ReturnRefundInput input
    ) {
        return service.requestForReturn(staff, returnKey, input);
    }

    @GetMapping("/api/v1/admin/orders/{orderKey}/refunds")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public RefundService.OrderRefunds orderRefunds(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey
    ) {
        return service.orderRefunds(staff, orderKey);
    }

    /** Order-level goodwill refund; always needs a second person's approval. */
    @PostMapping("/api/v1/admin/orders/{orderKey}/goodwill-refund")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public RefundService.RefundView goodwill(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey,
        @RequestBody RefundService.GoodwillInput input
    ) {
        return service.requestGoodwill(staff, orderKey, input);
    }

    @GetMapping("/api/v1/admin/refunds/{refundKey}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public RefundService.RefundView get(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String refundKey) {
        return service.get(staff, refundKey);
    }

    @PostMapping("/api/v1/admin/refunds/{refundKey}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public RefundService.RefundView retry(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable String refundKey
    ) {
        return service.retry(staff, refundKey);
    }
}
