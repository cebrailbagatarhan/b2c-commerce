package com.harf29.commerce.invoicing;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/invoices")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
public class AdminInvoiceController {
    private final InvoicePreparationService invoices;
    public AdminInvoiceController(InvoicePreparationService invoices) { this.invoices = invoices; }

    @GetMapping
    public InvoicePreparationService.Overview list(@RequestParam(defaultValue = "200") int limit) {
        return invoices.list(limit);
    }

    @PostMapping("/{orderKey}/prepare")
    public InvoicePreparationService.CustomerStatus prepare(@PathVariable String orderKey, @AuthenticationPrincipal StaffPrincipal staff) {
        return invoices.prepare(orderKey, staff.staffId());
    }
}
