package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public, read-only view of the shipping rule so product/cart pages never hard-code it. */
@RestController
public class ShippingInfoController {
    private final PricingProperties properties;

    public ShippingInfoController(PricingProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/v1/pricing/shipping-info")
    public ResponseEntity<ShippingInfo> info() {
        Integer min = properties.getDispatchMinBusinessDays();
        Integer max = properties.getDispatchMaxBusinessDays();
        boolean validRange = min != null && max != null && min >= 0 && max >= min && max <= 60;
        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(1)).cachePublic())
            .body(new ShippingInfo(
                "TRY",
                properties.getShippingGross(),
                properties.getFreeShippingThreshold(),
                validRange ? min : null,
                validRange ? max : null
            ));
    }

    public record ShippingInfo(
        String currency,
        BigDecimal shippingGross,
        BigDecimal freeShippingThreshold,
        Integer dispatchMinBusinessDays,
        Integer dispatchMaxBusinessDays
    ) {}
}
