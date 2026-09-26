package com.harf29.commerce.orderhistory;

import org.springframework.http.HttpStatus;

public class OrderHistoryException extends RuntimeException {
    private final HttpStatus status;

    public OrderHistoryException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
