package com.harf29.commerce.staff;

import com.harf29.commerce.brand.BrandProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "staff")
public class StaffProperties {
    private String sessionCookieName = "__Host-29harf_staff";
    private boolean cookieSecure = true;
    private int sessionTtlHours = 12;
    private int loginMaxAttempts = 8;
    private int loginEmailMaxAttempts = 30;
    // Aggregate per-client-address login limit across all e-mails.
    private int ipLoginMaxAttempts = 60;
    private String bootstrapEmail = "";
    private String bootstrapPassword = "";
    private boolean bootstrapResetExistingPassword;
    private boolean bootstrapResetTwoFactor;
    private String totpEncryptionKey = "";
    private String totpEncryptionKeyPrevious = "";
    private boolean totpRekeyEnabled;
    private String twoFactorRequiredRoles = "";
    private String twoFactorIssuer = BrandProperties.DEFAULT_BRAND_NAME;
    private int twoFactorMaxAttempts = 5;
    private int twoFactorChallengeMinutes = 5;

    public String getSessionCookieName() { return sessionCookieName; }
    public void setSessionCookieName(String value) { this.sessionCookieName = value; }
    public boolean isCookieSecure() { return cookieSecure; }
    public void setCookieSecure(boolean value) { this.cookieSecure = value; }
    public int getSessionTtlHours() { return sessionTtlHours; }
    public void setSessionTtlHours(int value) { this.sessionTtlHours = value; }
    public int getLoginMaxAttempts() { return loginMaxAttempts; }
    public void setLoginMaxAttempts(int value) { this.loginMaxAttempts = value; }
    public int getIpLoginMaxAttempts() { return ipLoginMaxAttempts; }
    public void setIpLoginMaxAttempts(int value) { this.ipLoginMaxAttempts = value; }
    public int getLoginEmailMaxAttempts() { return loginEmailMaxAttempts; }
    public void setLoginEmailMaxAttempts(int value) { this.loginEmailMaxAttempts = value; }
    public String getBootstrapEmail() { return bootstrapEmail; }
    public void setBootstrapEmail(String value) { this.bootstrapEmail = value == null ? "" : value.trim(); }
    public String getBootstrapPassword() { return bootstrapPassword; }
    public void setBootstrapPassword(String value) { this.bootstrapPassword = value == null ? "" : value; }
    public boolean isBootstrapResetExistingPassword() { return bootstrapResetExistingPassword; }
    public void setBootstrapResetExistingPassword(boolean value) { this.bootstrapResetExistingPassword = value; }

    public boolean isBootstrapResetTwoFactor() { return bootstrapResetTwoFactor; }
    public void setBootstrapResetTwoFactor(boolean value) { this.bootstrapResetTwoFactor = value; }
    /** Base64 of exactly 32 random bytes. No default: dev/test generate an ephemeral key, production must set it. */
    public String getTotpEncryptionKey() { return totpEncryptionKey; }
    public void setTotpEncryptionKey(String value) { this.totpEncryptionKey = value == null ? "" : value.trim(); }
    /** Comma-separated older keys (Base64 of 32 bytes each), used only to decrypt; never to encrypt new data. */
    public String getTotpEncryptionKeyPrevious() { return totpEncryptionKeyPrevious; }
    public void setTotpEncryptionKeyPrevious(String value) { this.totpEncryptionKeyPrevious = value == null ? "" : value.trim(); }
    /** Allows the administrator-triggered bulk re-encryption to write. Default off; a dry run is always allowed. */
    public boolean isTotpRekeyEnabled() { return totpRekeyEnabled; }
    public void setTotpRekeyEnabled(boolean value) { this.totpRekeyEnabled = value; }
    public String getTwoFactorRequiredRoles() { return twoFactorRequiredRoles; }
    public void setTwoFactorRequiredRoles(String value) { this.twoFactorRequiredRoles = value == null ? "" : value.trim(); }
    public String getTwoFactorIssuer() { return twoFactorIssuer; }
    public void setTwoFactorIssuer(String value) { this.twoFactorIssuer = value == null || value.isBlank() ? BrandProperties.DEFAULT_BRAND_NAME : value.trim(); }
    /** Wrong second-step codes tolerated per sign-in ticket and per account before a lockout. */
    public int getTwoFactorMaxAttempts() { return twoFactorMaxAttempts; }
    public void setTwoFactorMaxAttempts(int value) { this.twoFactorMaxAttempts = Math.max(3, Math.min(value, 20)); }
    public int getTwoFactorChallengeMinutes() { return twoFactorChallengeMinutes; }
    public void setTwoFactorChallengeMinutes(int value) { this.twoFactorChallengeMinutes = Math.max(1, Math.min(value, 15)); }

    /** Roles (upper case) that must have a second factor; empty means optional for everyone. */
    public java.util.Set<String> requiredRoleSet() {
        java.util.Set<String> roles = new java.util.TreeSet<>();
        for (String part : twoFactorRequiredRoles.split(",")) {
            String role = part.trim().toUpperCase(java.util.Locale.ROOT);
            if (!role.isEmpty()) roles.add(role);
        }
        return roles;
    }

    public boolean bootstrapConfigured() {
        return bootstrapEmail.contains("@") && bootstrapPassword.length() >= 12;
    }
}
