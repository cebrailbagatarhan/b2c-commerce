package com.harf29.commerce.productqa;

import org.springframework.http.HttpStatus;

public class ProductQaException extends RuntimeException {
    private final HttpStatus status;

    public ProductQaException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
