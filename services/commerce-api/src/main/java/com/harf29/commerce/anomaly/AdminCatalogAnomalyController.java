package com.harf29.commerce.anomaly;

import com.harf29.commerce.staff.StaffPrincipal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** View: ADMIN, MANAGEMENT, WAREHOUSE, CONTENT. Review: ADMIN, MANAGEMENT, WAREHOUSE. */
@RestController
@RequestMapping("/api/v1/admin/analytics/catalog-anomalies")
public class AdminCatalogAnomalyController {
    private final CatalogAnomalyService anomalies;

    public AdminCatalogAnomalyController(CatalogAnomalyService anomalies) {
        this.anomalies = anomalies;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE','CONTENT')")
    public CatalogAnomalyService.Page list(
        @RequestParam(required = false) String type,
        @RequestParam(required = false) String severity,
        @RequestParam(defaultValue = "ALL") String reviewed,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return anomalies.list(type, severity, reviewed, from, to, page, size);
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE','CONTENT')")
    public CatalogAnomalyService.Summary summary() {
        return anomalies.summary();
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE')")
    public CatalogAnomalyService.Anomaly review(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable long id,
        @RequestBody(required = false) CatalogAnomalyService.ReviewInput input
    ) {
        return anomalies.review(staff.staffId(), id, input);
    }
}
