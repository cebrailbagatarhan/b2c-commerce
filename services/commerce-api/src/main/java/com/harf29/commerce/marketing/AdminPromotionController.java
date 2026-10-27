package com.harf29.commerce.marketing;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Automatic promotions: CONTENT may view, only ADMIN and MANAGEMENT may change. */
@RestController
@RequestMapping("/api/v1/admin/promotions")
public class AdminPromotionController {
    private final AdminPromotionService promotions;

    public AdminPromotionController(AdminPromotionService promotions) {
        this.promotions = promotions;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminPromotionService.PromotionRow> list() {
        return promotions.list();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminPromotionService.PromotionDetail get(@PathVariable long id) {
        return promotions.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public AdminPromotionService.PromotionDetail create(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody AdminPromotionService.PromotionInput input
    ) {
        return promotions.create(principal.staffId(), input);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public AdminPromotionService.PromotionDetail update(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long id,
        @RequestBody AdminPromotionService.PromotionInput input
    ) {
        return promotions.update(principal.staffId(), id, input);
    }
}
