package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.CatalogSavedFilterService.SavedFilter;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Saved filter sets for the catalog lists: personal for every catalog role, shareable by ADMIN. */
@RestController
@RequestMapping("/api/v1/admin/catalog/saved-filters")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
public class CatalogSavedFilterController {
    private final CatalogSavedFilterService service;

    public CatalogSavedFilterController(CatalogSavedFilterService service) {
        this.service = service;
    }

    @GetMapping
    public List<SavedFilter> list(@AuthenticationPrincipal StaffPrincipal staff) {
        return service.list(staff);
    }

    @PostMapping
    public ResponseEntity<SavedFilter> create(@AuthenticationPrincipal StaffPrincipal staff, @RequestBody CreateRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "İstek gövdesi zorunludur.");
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(service.create(staff, request.name(), Boolean.TRUE.equals(request.shared()), request.filters()));
    }

    @PutMapping("/{id}")
    public SavedFilter update(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id, @RequestBody UpdateRequest request
    ) {
        if (request == null || request.version() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sürüm bilgisi zorunludur.");
        }
        return service.update(staff, id, request.version(), request.name(), request.shared(), request.filters());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id) {
        service.delete(staff, id);
        return ResponseEntity.noContent().build();
    }

    public record CreateRequest(String name, Boolean shared, Map<String, String> filters) {}
    public record UpdateRequest(Long version, String name, Boolean shared, Map<String, String> filters) {}
}
