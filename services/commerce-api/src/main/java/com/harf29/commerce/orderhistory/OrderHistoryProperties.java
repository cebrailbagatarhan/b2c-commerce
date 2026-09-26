package com.harf29.commerce.orderhistory;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "order-history")
public class OrderHistoryProperties {
    private String operationsToken = "";

    public String getOperationsToken() {
        return operationsToken;
    }

    public void setOperationsToken(String operationsToken) {
        this.operationsToken = operationsToken == null ? "" : operationsToken;
    }

    public boolean operationsEnabled() {
        return operationsToken != null && operationsToken.length() >= 24;
    }
}
