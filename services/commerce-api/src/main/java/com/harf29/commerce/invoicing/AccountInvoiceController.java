package com.harf29.commerce.invoicing;

import com.harf29.commerce.account.CustomerPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A customer downloads only their own issued invoice PDF. */
@RestController
@RequestMapping("/api/v1/account/orders/{orderKey}/invoice")
public class AccountInvoiceController {
    private final InvoiceDocumentService documents;

    public AccountInvoiceController(InvoiceDocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/document")
    public ResponseEntity<byte[]> document(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey
    ) {
        return InvoiceDocumentAdminController.attachment(documents.downloadForCustomer(principal.accountId(), orderKey));
    }
}
