package com.harf29.commerce.cart;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.cart.ReorderService.ReorderResult;
import com.harf29.commerce.orderhistory.OrderHistoryException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cart/reorder")
public class ReorderController {
    private final ReorderService reorder;

    public ReorderController(ReorderService reorder) {
        this.reorder = reorder;
    }

    @PostMapping("/{orderKey}")
    public ReorderResult reorder(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return reorder.reorder(principal.accountId(), orderKey);
    }

    @ExceptionHandler(OrderHistoryException.class)
    ResponseEntity<Map<String, String>> orderError(OrderHistoryException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(CartException.class)
    ResponseEntity<Map<String, String>> cartError(CartException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", exception.getMessage()));
    }
}
