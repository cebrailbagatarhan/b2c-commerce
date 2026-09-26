package com.harf29.commerce.orderhistory;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.orderhistory.OrderHistoryService.OrderDetail;
import com.harf29.commerce.orderhistory.OrderHistoryService.OrderSummary;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account/orders")
public class OrderHistoryController {
    private final OrderHistoryService orders;

    public OrderHistoryController(OrderHistoryService orders) {
        this.orders = orders;
    }

    @GetMapping
    public List<OrderSummary> list(@AuthenticationPrincipal CustomerPrincipal principal) {
        return orders.list(principal.accountId());
    }

    @GetMapping("/{orderKey}")
    public OrderDetail get(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return orders.get(principal.accountId(), orderKey);
    }

    @PostMapping("/{orderKey}/cancel")
    public OrderDetail cancel(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return orders.cancel(principal.accountId(), orderKey);
    }

    @ExceptionHandler(OrderHistoryException.class)
    ResponseEntity<Map<String, String>> domainError(OrderHistoryException exception) {
        return ResponseEntity.status(exception.status())
            .body(Map.of("error", exception.getMessage()));
    }
}
