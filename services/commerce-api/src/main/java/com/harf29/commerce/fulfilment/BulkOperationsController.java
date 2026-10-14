package com.harf29.commerce.fulfilment;

import com.harf29.commerce.staff.StaffPrincipal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
public class BulkOperationsController {
    private final BulkOperationsService service;
    public BulkOperationsController(BulkOperationsService service) { this.service = service; }

    @PostMapping("/orders/bulk/assignment")
    public BulkOperationsService.Response assign(@AuthenticationPrincipal StaffPrincipal staff, @RequestBody BulkOperationsService.AssignInput in) {
        return service.assign(staff, in);
    }
    @PostMapping("/returns/bulk/receive")
    public BulkOperationsService.Response receive(@AuthenticationPrincipal StaffPrincipal staff, @RequestBody BulkOperationsService.ReceiveInput in) {
        return service.receiveReturns(staff, in == null ? null : in.items());
    }
    @GetMapping("/order-search/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal StaffPrincipal staff, @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String status,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var out = service.export(staff, q, status, from, to);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=utf-8")
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"siparisler.csv\"")
            .header("X-Export-Count", String.valueOf(out.count()))
            .header("X-Export-Truncated", String.valueOf(out.truncated()))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(out.body());
    }
    @GetMapping("/assignable-staff")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT','WAREHOUSE')")
    public List<BulkOperationsService.StaffOption> staff() { return service.assignable(); }
}
