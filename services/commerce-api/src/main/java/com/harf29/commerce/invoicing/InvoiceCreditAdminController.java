package com.harf29.commerce.invoicing;

import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFormat;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Return (iade faturası) and cancellation (iptal belgesi) documents on /faturalar. Same roles as the sales
 * invoice: list, issue and retry ADMIN/MANAGEMENT, download ADMIN/MANAGEMENT/SUPPORT, every action audited.
 * The amounts and lines of a document come from the refund / order snapshots, never from the request.
 */
@RestController
@RequestMapping("/api/v1/admin/credit-documents")
public class InvoiceCreditAdminController {
    private final InvoiceCreditService credits;

    public InvoiceCreditAdminController(InvoiceCreditService credits) {
        this.credits = credits;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceCreditService.CreditOverview list(@RequestParam(defaultValue = "200") int limit) {
        return credits.overview(limit);
    }

    @PostMapping("/refunds/{refundKey}/issue")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceDocumentService.ActionResult issueReturn(
        @PathVariable String refundKey, @AuthenticationPrincipal StaffPrincipal staff
    ) {
        return credits.issueReturnManually(staff.staffId(), refundKey);
    }

    @PostMapping("/orders/{orderKey}/cancellation/issue")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceDocumentService.ActionResult issueCancellation(
        @PathVariable String orderKey, @AuthenticationPrincipal StaffPrincipal staff
    ) {
        return credits.issueCancellationManually(staff.staffId(), orderKey);
    }

    @PostMapping("/{documentKey}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceDocumentService.ActionResult retry(
        @PathVariable String documentKey, @AuthenticationPrincipal StaffPrincipal staff
    ) {
        return credits.retry(staff.staffId(), documentKey);
    }

    @GetMapping("/{documentKey}/document")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public ResponseEntity<byte[]> document(
        @PathVariable String documentKey,
        @RequestParam(defaultValue = "pdf") String format,
        @AuthenticationPrincipal StaffPrincipal staff
    ) {
        DocumentFormat parsed;
        try {
            parsed = DocumentFormat.valueOf(format.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvoiceException(HttpStatus.BAD_REQUEST, "Biçim pdf veya xml olmalıdır.");
        }
        return InvoiceDocumentAdminController.attachment(credits.downloadForStaff(staff.staffId(), documentKey, parsed));
    }
}
