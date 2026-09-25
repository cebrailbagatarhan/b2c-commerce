package com.harf29.commerce.cart;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "cart")
public class CartProperties {
    private String cookieName = "__Host-29harf_cart";
    private boolean cookieSecure = true;
    private int guestTtlDays = 30;
    private int maxLineQuantity = 20;
    private int maxDistinctItems = 100;

    public String getCookieName() {
        return cookieName;
    }

    public void setCookieName(String cookieName) {
        this.cookieName = cookieName;
    }

    public boolean isCookieSecure() {
        return cookieSecure;
    }

    public void setCookieSecure(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    public int getGuestTtlDays() {
        return guestTtlDays;
    }

    public void setGuestTtlDays(int guestTtlDays) {
        this.guestTtlDays = guestTtlDays;
    }

    public int getMaxLineQuantity() {
        return maxLineQuantity;
    }

    public void setMaxLineQuantity(int maxLineQuantity) {
        this.maxLineQuantity = maxLineQuantity;
    }

    public int getMaxDistinctItems() {
        return maxDistinctItems;
    }

    public void setMaxDistinctItems(int maxDistinctItems) {
        this.maxDistinctItems = maxDistinctItems;
    }
}
