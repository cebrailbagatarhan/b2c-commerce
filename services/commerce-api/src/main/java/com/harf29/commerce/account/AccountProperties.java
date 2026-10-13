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
    public long getRateWindowMinutes() { return rateWindowMinutes; }
    public void setRateWindowMinutes(long rateWindowMinutes) { this.rateWindowMinutes = rateWindowMinutes; }
    public long getRateBlockMinutes() { return rateBlockMinutes; }
    public void setRateBlockMinutes(long rateBlockMinutes) { this.rateBlockMinutes = rateBlockMinutes; }
}
