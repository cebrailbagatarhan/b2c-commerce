package com.harf29.commerce.invoicing;

import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFormat;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Invoice document actions next to the existing preparation endpoints in {@link AdminInvoiceController}. */
@RestController
@RequestMapping("/api/v1/admin/invoices")
public class InvoiceDocumentAdminController {
    private final InvoiceDocumentService documents;
    private final InvoiceBillingCorrectionService corrections;

    public InvoiceDocumentAdminController(InvoiceDocumentService documents, InvoiceBillingCorrectionService corrections) {
        this.documents = documents;
        this.corrections = corrections;
    }

    @PostMapping("/{orderKey}/issue")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceDocumentService.ActionResult issue(@PathVariable String orderKey, @AuthenticationPrincipal StaffPrincipal staff) {
        return documents.issueManually(staff.staffId(), orderKey);
    }

    @PostMapping("/{orderKey}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public InvoiceDocumentService.ActionResult retry(@PathVariable String orderKey, @AuthenticationPrincipal StaffPrincipal staff) {
        return documents.retry(staff.staffId(), orderKey);
    }

    @GetMapping("/{orderKey}/document")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public ResponseEntity<byte[]> document(
        @PathVariable String orderKey,
        @RequestParam(defaultValue = "pdf") String format,
        @AuthenticationPrincipal StaffPrincipal staff
    ) {
        DocumentFormat parsed;
        try {
            parsed = DocumentFormat.valueOf(format.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvoiceException(HttpStatus.BAD_REQUEST, "Biçim pdf veya xml olmalıdır.");
        }
        var file = documents.downloadForStaff(staff.staffId(), orderKey, parsed);
        return attachment(file);
    }

    public record CorrectionRequest(String type, String companyName, String taxOffice, String taxId, String reason) {}

    @PostMapping("/{orderKey}/billing-correction")
    @PreAuthorize("hasRole('ADMIN')")
    public InvoiceBillingCorrectionService.Result correct(
        @PathVariable String orderKey,
        @RequestBody CorrectionRequest body,
        @AuthenticationPrincipal StaffPrincipal staff
    ) {
        return corrections.correct(staff.staffId(), orderKey,
            new BillingProfile(body.type(), body.companyName(), body.taxOffice(), body.taxId()), body.reason());
    }

    static ResponseEntity<byte[]> attachment(InvoiceDocumentService.FileContent file) {
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.contentType()))
            .contentLength(file.content().length)
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(file.filename()).build().toString())
            .body(file.content());
    }
}
