package com.harf29.commerce.reports;

import com.harf29.commerce.reports.SalesReportModels.Query;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Aggregate sales reports. Read-only, MANAGEMENT and ADMIN only; never exposes customer data. */
@RestController
@RequestMapping("/api/v1/admin/analytics/sales-report")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
public class AdminSalesReportController {
    private final SalesReportService reports;

    public AdminSalesReportController(SalesReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/overview")
    public SalesReportModels.Overview overview(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "day") String group
    ) {
        return reports.overview(Query.of(from, to, group, null));
    }

    @GetMapping("/categories")
    public SalesReportModels.Dimension categories(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer top
    ) {
        return reports.dimension(Query.of(from, to, null, top), SalesReportService.DimensionKind.CATEGORY);
    }

    @GetMapping("/brands")
    public SalesReportModels.Dimension brands(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer top
    ) {
        return reports.dimension(Query.of(from, to, null, top), SalesReportService.DimensionKind.BRAND);
    }

    @GetMapping("/products")
    public SalesReportModels.Dimension products(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer top
    ) {
        return reports.dimension(Query.of(from, to, null, top), SalesReportService.DimensionKind.PRODUCT);
    }

    @GetMapping("/coupons")
    public SalesReportModels.Coupons coupons(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return reports.coupons(Query.of(from, to, null, null));
    }

    @GetMapping("/promotions")
    public SalesReportModels.Promotions promotions(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return reports.promotions(Query.of(from, to, null, null));
    }

    @GetMapping("/returns")
    public SalesReportModels.Returns returns(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "product") String dimension,
        @RequestParam(required = false) Integer top
    ) {
        return reports.returns(Query.of(from, to, null, top), dimension);
    }
}
