package com.harf29.commerce.staff;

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
    private String bootstrapEmail = "";
    private String bootstrapPassword = "";
    private boolean bootstrapResetExistingPassword;

    public String getSessionCookieName() { return sessionCookieName; }
    public void setSessionCookieName(String value) { this.sessionCookieName = value; }
    public boolean isCookieSecure() { return cookieSecure; }
    public void setCookieSecure(boolean value) { this.cookieSecure = value; }
    public int getSessionTtlHours() { return sessionTtlHours; }
    public void setSessionTtlHours(int value) { this.sessionTtlHours = value; }
    public int getLoginMaxAttempts() { return loginMaxAttempts; }
    public void setLoginMaxAttempts(int value) { this.loginMaxAttempts = value; }
    public int getLoginEmailMaxAttempts() { return loginEmailMaxAttempts; }
    public void setLoginEmailMaxAttempts(int value) { this.loginEmailMaxAttempts = value; }
    public String getBootstrapEmail() { return bootstrapEmail; }
    public void setBootstrapEmail(String value) { this.bootstrapEmail = value == null ? "" : value.trim(); }
    public String getBootstrapPassword() { return bootstrapPassword; }
    public void setBootstrapPassword(String value) { this.bootstrapPassword = value == null ? "" : value; }
    public boolean isBootstrapResetExistingPassword() { return bootstrapResetExistingPassword; }
    public void setBootstrapResetExistingPassword(boolean value) { this.bootstrapResetExistingPassword = value; }

    public boolean bootstrapConfigured() {
        return bootstrapEmail.contains("@") && bootstrapPassword.length() >= 12;
    }
}
