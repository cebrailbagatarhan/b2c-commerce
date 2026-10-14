package com.harf29.commerce.pricealert;

import org.springframework.http.HttpStatus;

public class PriceAlertException extends RuntimeException {
    private final HttpStatus status;

    public PriceAlertException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
