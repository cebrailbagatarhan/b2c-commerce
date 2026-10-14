package com.harf29.commerce.orderexport;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/order-exports")
public class OrderExportAdminController {
    private final OrderExportService service;
    private final OrderExportGateway gateway;

    public OrderExportAdminController(OrderExportService service, OrderExportGateway gateway) {
        this.service = service;
        this.gateway = gateway;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public OrderExportService.Page list(
        @RequestParam(defaultValue = "") String status,
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return service.list(status, q, page, size, gateway.enabled());
    }

    /** Export state of one order; {@code exists=false} when no job was created (e.g. not paid). */
    @GetMapping("/{orderKey}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public OrderExportService.Detail detail(@PathVariable String orderKey) {
        return service.detail(orderKey, gateway.enabled(), gateway.providerId());
    }

    @PostMapping("/{orderKey}/retry")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public OrderExportService.ActionResult retry(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey
    ) {
        return service.retry(staff.staffId(), orderKey);
    }

    @PostMapping("/{orderKey}/manual")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public OrderExportService.ActionResult manual(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey,
        @RequestBody Map<String, String> body
    ) {
        return service.markManual(staff.staffId(), orderKey, body.get("erpReference"), body.get("note"));
    }
}
