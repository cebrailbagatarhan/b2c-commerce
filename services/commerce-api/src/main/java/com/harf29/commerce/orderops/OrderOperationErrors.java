package com.harf29.commerce.orderops;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.harf29.commerce.returns.AdminReturnController;
import com.harf29.commerce.returns.CustomerReturnController;

@RestControllerAdvice(assignableTypes={AdminOrderDetailController.class,AdminReturnController.class,CustomerReturnController.class})
public class OrderOperationErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> domain(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("error",error.getReason()==null?"İşlem yapılamadı.":error.getReason()));
    }
}
