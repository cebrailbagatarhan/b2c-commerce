package com.harf29.commerce.stockalert;

import org.springframework.http.HttpStatus;

public class StockAlertException extends RuntimeException {
    private final HttpStatus status;

    public StockAlertException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
