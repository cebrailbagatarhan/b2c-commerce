package com.harf29.commerce.anomaly;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Thresholds for stock and price anomaly detection. All overridable with environment variables
 * (see docs/development/ORTAM_DEGISKENLERI.md). A stock change is only an anomaly when BOTH the
 * percentage and the absolute-unit threshold are met, so tiny stock levels do not flood the list.
 */
@ConfigurationProperties(prefix = "catalog.anomaly")
public record CatalogAnomalyProperties(
    Boolean enabled,
    BigDecimal stockDropPercent,
    BigDecimal stockDropMinUnits,
    BigDecimal stockJumpPercent,
    BigDecimal stockJumpMinUnits,
    BigDecimal priceChangePercent,
    BigDecimal priceCriticalPercent
) {
    public CatalogAnomalyProperties {
        if (enabled == null) enabled = true;
        if (stockDropPercent == null || stockDropPercent.signum() <= 0) stockDropPercent = new BigDecimal("70");
        if (stockDropMinUnits == null || stockDropMinUnits.signum() < 0) stockDropMinUnits = new BigDecimal("20");
        if (stockJumpPercent == null || stockJumpPercent.signum() <= 0) stockJumpPercent = new BigDecimal("300");
        if (stockJumpMinUnits == null || stockJumpMinUnits.signum() < 0) stockJumpMinUnits = new BigDecimal("100");
        if (priceChangePercent == null || priceChangePercent.signum() <= 0) priceChangePercent = new BigDecimal("30");
        if (priceCriticalPercent == null || priceCriticalPercent.signum() <= 0) priceCriticalPercent = new BigDecimal("70");
    }
}
