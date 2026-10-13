package com.harf29.commerce.stockalert;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.stockalert.StockAlertService.StockAlertView;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account/stock-alerts")
public class StockAlertController {
    private final StockAlertService alerts;

    public StockAlertController(StockAlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public List<StockAlertView> list(@AuthenticationPrincipal CustomerPrincipal principal) {
        return alerts.list(principal.accountId());
    }

    @PutMapping("/{skuCode}")
    public StockAlertView subscribe(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode
    ) {
        return alerts.subscribe(principal.accountId(), skuCode);
    }

    @DeleteMapping("/{skuCode}")
    public ResponseEntity<Void> cancel(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode
    ) {
        alerts.cancel(principal.accountId(), skuCode);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(StockAlertException.class)
    ResponseEntity<Map<String, String>> failed(StockAlertException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .body(Map.of("error", "Çok fazla istek. Lütfen biraz sonra tekrar dene."));
    }
}
