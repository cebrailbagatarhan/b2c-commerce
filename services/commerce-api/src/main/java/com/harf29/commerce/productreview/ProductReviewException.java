package com.harf29.commerce.productreview;

import org.springframework.http.HttpStatus;

public class ProductReviewException extends RuntimeException {
    private final HttpStatus status;

    public ProductReviewException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
