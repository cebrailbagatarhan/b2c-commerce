package com.harf29.commerce.approval;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "approval")
public class ApprovalProperties {
    private int expiryHours = 48;
    /** Placeholder business decision: refunds strictly above this amount need a second person. */
    private BigDecimal refundThreshold = new BigDecimal("1000.00");
    private boolean staffActionsEnabled;
    private int staleWarningHours = 24;

    public int getExpiryHours() { return expiryHours; }
    public void setExpiryHours(int value) { this.expiryHours = Math.max(1, value); }
    public BigDecimal getRefundThreshold() { return refundThreshold; }
    public void setRefundThreshold(BigDecimal value) { this.refundThreshold = value; }
    public boolean isStaffActionsEnabled() { return staffActionsEnabled; }
    public void setStaffActionsEnabled(boolean value) { this.staffActionsEnabled = value; }
    public int getStaleWarningHours() { return staleWarningHours; }
    public void setStaleWarningHours(int value) { this.staleWarningHours = Math.max(1, value); }
}
