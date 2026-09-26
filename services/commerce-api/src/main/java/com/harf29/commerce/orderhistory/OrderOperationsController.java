package com.harf29.commerce.orderhistory;

import com.harf29.commerce.orderhistory.OrderHistoryService.OrderDetail;
import com.harf29.commerce.orderhistory.OrderHistoryService.ShipmentInput;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/orders")
public class OrderOperationsController {
    private final OrderHistoryService orders;

    public OrderOperationsController(OrderHistoryService orders) {
        this.orders = orders;
    }

    @PutMapping("/{orderKey}/shipments")
    public OrderDetail upsertShipment(
        @RequestHeader(name = "X-Operations-Token", required = false) String token,
        @PathVariable String orderKey,
        @RequestBody ShipmentInput input
    ) {
        return orders.upsertShipment(token, orderKey, input);
    }

    @ExceptionHandler(OrderHistoryException.class)
    ResponseEntity<Map<String, String>> domainError(OrderHistoryException exception) {
        return ResponseEntity.status(exception.status())
            .body(Map.of("error", exception.getMessage()));
    }
}
