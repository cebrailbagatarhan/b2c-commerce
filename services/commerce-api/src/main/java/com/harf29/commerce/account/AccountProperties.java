package com.harf29.commerce.account;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "account")
public class AccountProperties {
    private boolean previewMode;
    private boolean exposeTestTokens;
    private String sessionCookieName = "__Host-29harf_session";
    private boolean cookieSecure = true;
    private long sessionTtlHours = 168;
    private long verificationTtlMinutes = 30;
    private long passwordResetTtlMinutes = 20;
    private int loginMaxAttempts = 6;
    private int loginEmailMaxAttempts = 20;
    private int resetMaxAttempts = 5;
    private int registerMaxAttempts = 5;
    // Aggregate per-client-address limits (all e-mails together); generous, NAT/office friendly.
    private int ipLoginMaxAttempts = 150;
    private int ipRegisterMaxAttempts = 30;
    private int ipResetMaxAttempts = 30;
    private int passwordChangeMaxAttempts = 5;
    private int exportMaxAttempts = 3;
    private int emailChangeMaxAttempts = 5;
    private long emailChangeTtlMinutes = 60;
    private long emailChangeUndoHours = 72;
    private int deleteMaxAttempts = 5;
    private int couponFailureMaxAttempts = 10;
    private int couponFailureAccountMaxAttempts = 20;
    private long rateWindowMinutes = 15;
    private long rateBlockMinutes = 15;

    public boolean isPreviewMode() { return previewMode; }
    public void setPreviewMode(boolean previewMode) { this.previewMode = previewMode; }
    public boolean isExposeTestTokens() { return exposeTestTokens; }
    public void setExposeTestTokens(boolean exposeTestTokens) { this.exposeTestTokens = exposeTestTokens; }
    public String getSessionCookieName() { return sessionCookieName; }
    public void setSessionCookieName(String sessionCookieName) { this.sessionCookieName = sessionCookieName; }
    public boolean isCookieSecure() { return cookieSecure; }
    public void setCookieSecure(boolean cookieSecure) { this.cookieSecure = cookieSecure; }
    public long getSessionTtlHours() { return sessionTtlHours; }
    public void setSessionTtlHours(long sessionTtlHours) { this.sessionTtlHours = sessionTtlHours; }
    public long getVerificationTtlMinutes() { return verificationTtlMinutes; }
    public void setVerificationTtlMinutes(long verificationTtlMinutes) { this.verificationTtlMinutes = verificationTtlMinutes; }
    public long getPasswordResetTtlMinutes() { return passwordResetTtlMinutes; }
    public void setPasswordResetTtlMinutes(long passwordResetTtlMinutes) { this.passwordResetTtlMinutes = passwordResetTtlMinutes; }
    public int getLoginMaxAttempts() { return loginMaxAttempts; }
    public void setLoginMaxAttempts(int loginMaxAttempts) { this.loginMaxAttempts = loginMaxAttempts; }
    public int getLoginEmailMaxAttempts() { return loginEmailMaxAttempts; }
    public void setLoginEmailMaxAttempts(int loginEmailMaxAttempts) { this.loginEmailMaxAttempts = loginEmailMaxAttempts; }
    public int getResetMaxAttempts() { return resetMaxAttempts; }
    public void setResetMaxAttempts(int resetMaxAttempts) { this.resetMaxAttempts = resetMaxAttempts; }
    public int getRegisterMaxAttempts() { return registerMaxAttempts; }
    public void setRegisterMaxAttempts(int registerMaxAttempts) { this.registerMaxAttempts = registerMaxAttempts; }
    public int getIpLoginMaxAttempts() { return ipLoginMaxAttempts; }
    public void setIpLoginMaxAttempts(int value) { this.ipLoginMaxAttempts = value; }
    public int getIpRegisterMaxAttempts() { return ipRegisterMaxAttempts; }
    public void setIpRegisterMaxAttempts(int value) { this.ipRegisterMaxAttempts = value; }
    public int getIpResetMaxAttempts() { return ipResetMaxAttempts; }
    public void setIpResetMaxAttempts(int value) { this.ipResetMaxAttempts = value; }
    public int getPasswordChangeMaxAttempts() { return passwordChangeMaxAttempts; }
    public void setPasswordChangeMaxAttempts(int value) { this.passwordChangeMaxAttempts = value; }
    public int getEmailChangeMaxAttempts() { return emailChangeMaxAttempts; }
    public void setEmailChangeMaxAttempts(int value) { this.emailChangeMaxAttempts = value; }
    /** Hours the old address may undo a confirmed e-mail change; 0 turns the undo link off. */
    public long getEmailChangeUndoHours() { return emailChangeUndoHours; }
    public void setEmailChangeUndoHours(long value) { this.emailChangeUndoHours = Math.max(0, Math.min(value, 24 * 30)); }
    public long getEmailChangeTtlMinutes() { return emailChangeTtlMinutes; }
    public void setEmailChangeTtlMinutes(long value) { this.emailChangeTtlMinutes = value; }
    public int getExportMaxAttempts() { return exportMaxAttempts; }
    public void setExportMaxAttempts(int value) { this.exportMaxAttempts = value; }
    public int getDeleteMaxAttempts() { return deleteMaxAttempts; }
    public void setDeleteMaxAttempts(int value) { this.deleteMaxAttempts = value; }
    public int getCouponFailureMaxAttempts() { return couponFailureMaxAttempts; }
    public void setCouponFailureMaxAttempts(int value) { this.couponFailureMaxAttempts = value; }
    public int getCouponFailureAccountMaxAttempts() { return couponFailureAccountMaxAttempts; }
    public void setCouponFailureAccountMaxAttempts(int value) { this.couponFailureAccountMaxAttempts = value; }
    public long getRateWindowMinutes() { return rateWindowMinutes; }
    public void setRateWindowMinutes(long rateWindowMinutes) { this.rateWindowMinutes = rateWindowMinutes; }
    public long getRateBlockMinutes() { return rateBlockMinutes; }
    public void setRateBlockMinutes(long rateBlockMinutes) { this.rateBlockMinutes = rateBlockMinutes; }
}
