package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "pricing")
public class PricingProperties {
    private BigDecimal shippingGross = new BigDecimal("79.90");
    private BigDecimal freeShippingThreshold = new BigDecimal("1500.00");
    private BigDecimal shippingVatRate = new BigDecimal("20.00");

    public BigDecimal getShippingGross() {
        return shippingGross;
    }

    public void setShippingGross(BigDecimal shippingGross) {
        this.shippingGross = shippingGross;
    }

    public BigDecimal getFreeShippingThreshold() {
        return freeShippingThreshold;
    }

    public void setFreeShippingThreshold(BigDecimal freeShippingThreshold) {
        this.freeShippingThreshold = freeShippingThreshold;
    }

    public BigDecimal getShippingVatRate() {
        return shippingVatRate;
    }

    public void setShippingVatRate(BigDecimal shippingVatRate) {
        this.shippingVatRate = shippingVatRate;
    }
}
