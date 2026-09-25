package com.harf29.commerce.pricing;

import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pricing")
public class PricingController {
    private final PricingService pricing;

    public PricingController(PricingService pricing) {
        this.pricing = pricing;
    }

    @PostMapping("/quote")
    public Quote quote(@RequestBody QuoteRequest request) {
        return pricing.quote(request.lines(), request.couponCode());
    }

    @ExceptionHandler(PricingException.class)
    ResponseEntity<Map<String, String>> pricingError(PricingException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    public record QuoteRequest(List<QuoteLineInput> lines, String couponCode) {}
}
