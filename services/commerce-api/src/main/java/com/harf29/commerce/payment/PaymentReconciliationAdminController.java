package com.harf29.commerce.payment;

import com.harf29.commerce.order.OrderException;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/payments/reconciliation")
public class PaymentReconciliationAdminController {
    private final PaymentReconciliationAdminService service;

    public PaymentReconciliationAdminController(PaymentReconciliationAdminService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public PaymentReconciliationAdminService.Page list(
        @RequestParam(defaultValue = "open") String state,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return service.list(state, page, size);
    }

    @GetMapping("/{orderKey}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public PaymentReconciliationAdminService.Detail detail(@PathVariable String orderKey) {
        return service.detail(orderKey);
    }

    @PostMapping("/{orderKey}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public PaymentReconciliationAdminService.RetryResult retry(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey
    ) {
        return service.retry(staff.staffId(), orderKey);
    }

    @PostMapping("/{orderKey}/resolve")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public PaymentReconciliationAdminService.ResolveResult resolve(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey,
        @RequestBody Map<String, String> body
    ) {
        return service.resolve(staff.staffId(), orderKey, body.get("note"));
    }

    @ExceptionHandler(PaymentException.class)
    ResponseEntity<Map<String, String>> paymentError(PaymentException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(OrderException.class)
    ResponseEntity<Map<String, String>> orderError(OrderException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }
}
