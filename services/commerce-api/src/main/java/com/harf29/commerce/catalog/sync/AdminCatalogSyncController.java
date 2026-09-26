package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/catalog/sync")
public class AdminCatalogSyncController {
    private final CatalogGateway gateway;
    private final CatalogSyncJobService jobs;
    private final CatalogSyncRunRepository runs;
    private final StaffAuditRepository audit;

    public AdminCatalogSyncController(
        CatalogGateway gateway,
        CatalogSyncJobService jobs,
        CatalogSyncRunRepository runs,
        StaffAuditRepository audit
    ) {
        this.gateway = gateway;
        this.jobs = jobs;
        this.runs = runs;
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public SyncStatus status() {
        return new SyncStatus(
            gateway.source(),
            gateway.configured(),
            gateway.configured()
                ? "Netsis adapter yapılandırılmış; senkronizasyon kalıcı job kuyruğu üzerinden çalışır."
                : "Netsis adapter kapalı. Gerçek endpoint/kimlik/firma/şube/depo bilgileri girilmeden sahte veri çekilmez.",
            runs.recent(20)
        );
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public EnqueueResult enqueue(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestParam(defaultValue = "DELTA") String mode
    ) {
        if (!gateway.configured()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Netsis bağlantısı yapılandırılmadı; senkronizasyon başlatılmadı."
            );
        }

        CatalogSyncMode parsed;
        try {
            parsed = CatalogSyncMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sync modu FULL veya DELTA olmalı.");
        }

        long jobId = jobs.enqueue(parsed);
        audit.record(
            principal.staffId(),
            "CATALOG_SYNC_ENQUEUE",
            "CATALOG_SYNC",
            String.valueOf(jobId),
            java.util.Map.of("mode", parsed.name(), "source", gateway.source())
        );
        return new EnqueueResult(jobId, parsed.name(), gateway.source());
    }

    public record SyncStatus(
        String source,
        boolean configured,
        String note,
        List<CatalogSyncRunRepository.SyncRunRow> recentRuns
    ) {}

    public record EnqueueResult(long jobId, String mode, String source) {}
}
