package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/catalog/products/{productId}/variants")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
public class AdminVariantController {
    private final AdminVariantService variants;
    private final AdminVariantCreationService creation;
    public AdminVariantController(AdminVariantService variants, AdminVariantCreationService creation) { this.variants = variants; this.creation=creation; }

    @GetMapping("/options")
    public java.util.List<AdminVariantCreationService.Option> options(@RequestParam(defaultValue="") String q) { return creation.options(q); }

    @PostMapping("/options")
    public AdminVariantCreationService.Option addOption(@AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,@RequestBody AdminVariantCreationService.OptionInput input) { return creation.addOption(principal.staffId(),productId,input); }

    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public AdminVariantService.Variant create(@AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,@RequestBody AdminVariantCreationService.Create input) { return creation.create(principal.staffId(),productId,input); }


    @GetMapping
    public AdminVariantService.Page list(@PathVariable long productId,
        @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "ALL") String state,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return variants.list(productId, q, state, page, size);
    }

    @PutMapping("/{skuId}")
    public AdminVariantService.Variant update(@AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId, @PathVariable long skuId, @RequestBody AdminVariantService.Edit input) {
        return variants.update(principal.staffId(), productId, skuId, input);
    }

    @GetMapping("/{skuId}")
    public AdminVariantService.Variant detail(@PathVariable long productId, @PathVariable long skuId) {
        return variants.detail(productId, skuId);
    }
}
