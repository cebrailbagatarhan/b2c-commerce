package com.harf29.commerce.system;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/system-health")
public class SystemHealthController {
    private final SystemHealthService service;

    public SystemHealthController(SystemHealthService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public SystemHealthService.Report report() {
        return service.report();
    }

    /** kind: durable-jobs | search-outbox | stock-alert-events | price-alert-events. Notification retry lives in /notifications. */
    @PostMapping("/{kind}/{id}/requeue")
    @PreAuthorize("hasRole('ADMIN')")
    public SystemHealthService.RequeueResult requeue(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String kind,
        @PathVariable long id
    ) {
        return service.requeue(staff.staffId(), kind, id);
    }
}
