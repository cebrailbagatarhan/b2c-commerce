package com.harf29.commerce.invoicing;

import org.springframework.http.HttpStatus;

/** Domain error of the invoice document flow; rendered as {"error": message} by {@link InvoiceErrors}. */
public class InvoiceException extends RuntimeException {
    private final HttpStatus status;

    public InvoiceException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
