package com.harf29.commerce.order;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.order.OrderService.PreparedOrder;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    public PreparedOrder prepare(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        return orders.prepare(principal.accountId(), idempotencyKey);
    }

    @GetMapping("/{orderKey}")
    public PreparedOrder get(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return orders.get(principal.accountId(), orderKey);
    }

    @ExceptionHandler(OrderException.class)
    ResponseEntity<Map<String, String>> orderError(OrderException exception) {
        return ResponseEntity.status(exception.status())
            .body(Map.of("error", exception.getMessage()));
    }
}
