package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.RequiredAttributeService.AttributeRow;
import com.harf29.commerce.catalog.admin.RequiredAttributeService.CategoryRequirement;
import com.harf29.commerce.catalog.admin.RequiredAttributeService.MissingAttribute;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Required category attributes: read for catalog staff, change for ADMIN and MANAGEMENT only. */
@RestController
@RequestMapping("/api/v1/admin/catalog")
public class RequiredAttributeController {
    private final RequiredAttributeService service;

    public RequiredAttributeController(RequiredAttributeService service) {
        this.service = service;
    }

    @GetMapping("/attributes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AttributeRow> attributes() {
        return service.attributes();
    }

    @GetMapping("/required-attributes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<CategoryRequirement> requirements() {
        return service.requirements();
    }

    @PutMapping("/categories/{categoryId}/required-attributes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public CategoryRequirement replace(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long categoryId,
        @RequestBody ReplaceRequest request
    ) {
        return service.replace(principal.staffId(), categoryId, request == null ? null : request.attributeIds());
    }

    @GetMapping("/products/{productId}/missing-attributes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<MissingAttribute> missing(@PathVariable long productId) {
        return service.missingFor(productId);
    }

    public record ReplaceRequest(List<Long> attributeIds) {}
}
