package com.harf29.commerce.invoicing;

import com.harf29.commerce.account.CustomerPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A customer downloads only the issued credit / cancellation PDF of their own order. */
@RestController
@RequestMapping("/api/v1/account/orders/{orderKey}/credit-documents")
public class AccountCreditDocumentController {
    private final InvoiceCreditService credits;

    public AccountCreditDocumentController(InvoiceCreditService credits) {
        this.credits = credits;
    }

    @GetMapping("/{documentKey}/document")
    public ResponseEntity<byte[]> document(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String orderKey,
        @PathVariable String documentKey
    ) {
        return InvoiceDocumentAdminController.attachment(
            credits.downloadForCustomer(principal.accountId(), orderKey, documentKey));
    }
}
