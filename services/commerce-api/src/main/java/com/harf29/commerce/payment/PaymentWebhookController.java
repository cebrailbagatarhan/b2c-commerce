package com.harf29.commerce.payment;

import com.harf29.commerce.order.OrderException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public by design (providers cannot hold a session or CSRF token). Authenticity comes
 * only from the gateway's signature verification over the raw body. Nothing from the
 * payload or headers is logged.
 */
@RestController
@RequestMapping("/api/v1/payments/webhooks")
public class PaymentWebhookController {
    private final PaymentWebhookService webhooks;

    public PaymentWebhookController(PaymentWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/{provider}")
    public ResponseEntity<Map<String, Object>> receive(
        @PathVariable String provider,
        @RequestBody byte[] rawBody,
        HttpServletRequest request
    ) {
        Map<String, String> headers = new HashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name.toLowerCase(java.util.Locale.ROOT), request.getHeader(name));
        }
        var result = webhooks.handle(provider, rawBody, headers);
        return ResponseEntity.ok(Map.of(
            "received", true,
            "duplicate", result.duplicate()
        ));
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
