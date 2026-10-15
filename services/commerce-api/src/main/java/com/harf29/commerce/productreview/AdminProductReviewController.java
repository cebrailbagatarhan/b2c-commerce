package com.harf29.commerce.productreview;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/product-reviews")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT','CONTENT')")
public class AdminProductReviewController {
    private final ProductReviewModerationService service;

    public AdminProductReviewController(ProductReviewModerationService service) {
        this.service = service;
    }

    @GetMapping
    public ProductReviewModerationService.Queue queue(
        @RequestParam(defaultValue = "") String status,
        @RequestParam(defaultValue = "") String productSlug,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return service.queue(status, productSlug, page, size);
    }

    @GetMapping("/{id}")
    public ProductReviewModerationService.StaffReview get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/{id}/reply")
    public ProductReviewModerationService.StaffReview reply(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id, @RequestBody ReplyRequest body
    ) {
        return service.reply(staff.staffId(), id, body.reply());
    }

    @PostMapping("/{id}/publish")
    public ProductReviewModerationService.StaffReview publish(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id
    ) {
        return service.publish(staff.staffId(), id);
    }

    @PostMapping("/{id}/reject")
    public ProductReviewModerationService.StaffReview reject(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id, @RequestBody ReasonRequest body
    ) {
        return service.reject(staff.staffId(), id, body.reason());
    }

    @PostMapping("/{id}/hide")
    public ProductReviewModerationService.StaffReview hide(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id,
        @RequestBody(required = false) ReasonRequest body
    ) {
        return service.hide(staff.staffId(), id, body == null ? null : body.reason());
    }

    public record ReplyRequest(String reply) {}

    public record ReasonRequest(String reason) {}

    @ExceptionHandler(ProductReviewException.class)
    ResponseEntity<Map<String, String>> failed(ProductReviewException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }
}
