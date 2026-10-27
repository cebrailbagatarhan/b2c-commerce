package com.harf29.commerce.invoicing;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {
    InvoiceDocumentAdminController.class, AccountInvoiceController.class, InvoiceCreditAdminController.class,
    AccountCreditDocumentController.class
})
class InvoiceErrors {
    @ExceptionHandler(InvoiceException.class)
    ResponseEntity<Map<String, String>> invoice(InvoiceException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(com.harf29.commerce.checkout.CheckoutException.class)
    ResponseEntity<Map<String, String>> validation(com.harf29.commerce.checkout.CheckoutException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }
}
