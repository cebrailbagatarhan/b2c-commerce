package com.harf29.commerce.catalog.admin;

import java.util.List;
import java.util.UUID;
import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/catalog/imports")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
public class AdminCatalogImportController {
    private final AdminCatalogImportService imports;
    public AdminCatalogImportController(AdminCatalogImportService imports){this.imports=imports;}
    @PostMapping("/preview")
    public AdminCatalogImportService.Preview preview(@AuthenticationPrincipal StaffPrincipal staff,@RequestBody List<AdminCatalogImportService.Row> rows){return imports.preview(staff.staffId(),rows);}
    @PostMapping("/{id}/apply")
    public AdminCatalogImportService.Preview apply(@AuthenticationPrincipal StaffPrincipal staff,@PathVariable UUID id){return imports.apply(staff.staffId(),id);}
}
