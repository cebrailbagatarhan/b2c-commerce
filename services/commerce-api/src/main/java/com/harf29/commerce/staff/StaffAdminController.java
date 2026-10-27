package com.harf29.commerce.staff;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class StaffAdminController {
    private final StaffAdminService service;
    private final StaffAuditQueryService auditQuery;
    private final StaffTotpRekeyService rekey;

    public StaffAdminController(StaffAdminService service, StaffAuditQueryService auditQuery, StaffTotpRekeyService rekey) {
        this.service = service;
        this.auditQuery = auditQuery;
        this.rekey = rekey;
    }

    /** Re-encrypts staff TOTP secrets with the current key. Dry run by default; writing needs STAFF_TOTP_REKEY_ENABLED. */
    @PostMapping("/staff/two-factor-rekey")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffTotpRekeyService.Report rekeyTwoFactor(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestParam(defaultValue = "true") boolean dryRun
    ) {
        return rekey.run(dryRun, principal.staffId());
    }

    @GetMapping("/staff")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.PageResult<StaffAdminService.StaffView> list(
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String role,
        @RequestParam(required = false, name = "q") String query,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return service.list(status, role, query, page, size);
    }

    @GetMapping("/staff/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.StaffView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/staff")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<StaffAdminService.StaffView> create(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody StaffAdminService.CreateInput input
    ) {
        return ResponseEntity.status(201).body(service.create(principal.staffId(), input));
    }

    @PatchMapping("/staff/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.StaffView update(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long id,
        @RequestBody StaffAdminService.UpdateInput input
    ) {
        return service.update(principal.staffId(), id, input);
    }

    @PostMapping("/staff/{id}/deactivate")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.StaffView deactivate(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id
    ) {
        return service.deactivate(principal.staffId(), id);
    }

    @PostMapping("/staff/{id}/reactivate")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.StaffView reactivate(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id
    ) {
        return service.reactivate(principal.staffId(), id);
    }

    @PostMapping("/staff/{id}/reset-password")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.ResetResult resetPassword(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id
    ) {
        return service.resetPassword(principal.staffId(), id);
    }

    @PostMapping("/staff/{id}/reset-2fa")
    @PreAuthorize("hasRole('ADMIN')")
    public StaffAdminService.StaffView resetTwoFactor(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id
    ) {
        return service.resetTwoFactor(principal.staffId(), id);
    }

    @GetMapping("/audit-events")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public StaffAuditQueryService.AuditPage auditEvents(
        @RequestParam(required = false) Long actorId,
        @RequestParam(required = false) String actor,
        @RequestParam(required = false) String action,
        @RequestParam(required = false) String targetType,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        return auditQuery.search(actorId, actor, action, targetType, from, to, page, size);
    }
}
