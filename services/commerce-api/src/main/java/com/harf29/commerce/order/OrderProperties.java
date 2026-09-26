package com.harf29.commerce.order;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "order")
public class OrderProperties {
    private int reservationTtlMinutes = 15;
    private int reconciliationBaseBackoffSeconds = 30;
    private int reconciliationMaxBackoffSeconds = 3600;
    private int reconciliationMaxAttempts = 12;

    public int getReservationTtlMinutes() {
        return reservationTtlMinutes;
    }

    public void setReservationTtlMinutes(int reservationTtlMinutes) {
        this.reservationTtlMinutes = reservationTtlMinutes;
    }

    public int getReconciliationBaseBackoffSeconds() {
        return reconciliationBaseBackoffSeconds;
    }

    public void setReconciliationBaseBackoffSeconds(int value) {
        this.reconciliationBaseBackoffSeconds = value;
    }

    public int getReconciliationMaxBackoffSeconds() {
        return reconciliationMaxBackoffSeconds;
    }

    public void setReconciliationMaxBackoffSeconds(int value) {
        this.reconciliationMaxBackoffSeconds = value;
    }

    public int getReconciliationMaxAttempts() {
        return reconciliationMaxAttempts;
    }

    public void setReconciliationMaxAttempts(int value) {
        this.reconciliationMaxAttempts = value;
    }
}
