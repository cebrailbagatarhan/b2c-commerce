package com.harf29.commerce.pricealert;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.pricealert.PriceAlertService.PriceAlertView;
import java.math.BigDecimal;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account/price-alerts")
public class PriceAlertController {
    private final PriceAlertService alerts;

    public PriceAlertController(PriceAlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public List<PriceAlertView> list(@AuthenticationPrincipal CustomerPrincipal principal) {
        return alerts.list(principal.accountId());
    }

    /** Idempotent: repeating the call with the same body changes nothing; a new targetPrice replaces the old one. */
    @PutMapping("/{skuCode}")
    public PriceAlertView subscribe(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode,
        @RequestBody(required = false) PriceAlertRequest request
    ) {
        return alerts.subscribe(principal.accountId(), skuCode, request == null ? null : request.targetPrice());
    }

    @DeleteMapping("/{skuCode}")
    public ResponseEntity<Void> cancel(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode
    ) {
        alerts.cancel(principal.accountId(), skuCode);
        return ResponseEntity.noContent().build();
    }

    public record PriceAlertRequest(BigDecimal targetPrice) {}

    @ExceptionHandler(PriceAlertException.class)
    ResponseEntity<Map<String, String>> failed(PriceAlertException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .body(Map.of("error", "Çok fazla istek. Lütfen biraz sonra tekrar dene."));
    }
}
