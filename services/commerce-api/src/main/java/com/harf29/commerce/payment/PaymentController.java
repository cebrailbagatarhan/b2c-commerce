package com.harf29.commerce.payment;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.order.OrderException;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer payment endpoints live under /api/v1/orders/** so they inherit the existing
 * CUSTOMER role requirement and CSRF protection. The public config route is read-only.
 */
@RestController
public class PaymentController {
    private final PaymentStartService payments;

    public PaymentController(PaymentStartService payments) {
        this.payments = payments;
    }

    @GetMapping("/api/v1/payments/config")
    public PaymentStartService.PaymentConfig config() {
        return payments.config();
    }

    @PostMapping("/api/v1/orders/{orderKey}/payment")
    public PaymentStartService.StartResult start(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return payments.start(principal.accountId(), orderKey);
    }

    @PostMapping("/api/v1/orders/{orderKey}/payment/demo-outcome")
    public PaymentStartService.DemoResult demoOutcome(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey,
        @RequestBody Map<String, String> body
    ) {
        return payments.demoOutcome(principal.accountId(), orderKey, body.get("outcome"));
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
