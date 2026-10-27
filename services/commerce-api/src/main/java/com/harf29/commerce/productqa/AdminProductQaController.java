package com.harf29.commerce.productqa;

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
@RequestMapping("/api/v1/admin/product-questions")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT','CONTENT')")
public class AdminProductQaController {
    private final ProductQaModerationService service;

    public AdminProductQaController(ProductQaModerationService service) {
        this.service = service;
    }

    @GetMapping
    public ProductQaModerationService.Queue queue(
        @RequestParam(defaultValue = "") String status,
        @RequestParam(defaultValue = "") String productSlug,
        @RequestParam(defaultValue = "false") boolean unanswered,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return service.queue(status, productSlug, unanswered, page, size);
    }

    @GetMapping("/{id}")
    public ProductQaModerationService.StaffQuestion get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/{id}/answer")
    public ProductQaModerationService.StaffQuestion answer(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id, @RequestBody AnswerRequest body
    ) {
        return service.answer(staff.staffId(), id, body.answer());
    }

    @PostMapping("/{id}/publish")
    public ProductQaModerationService.StaffQuestion publish(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id
    ) {
        return service.publish(staff.staffId(), id);
    }

    @PostMapping("/{id}/reject")
    public ProductQaModerationService.StaffQuestion reject(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id, @RequestBody ReasonRequest body
    ) {
        return service.reject(staff.staffId(), id, body.reason());
    }

    @PostMapping("/{id}/hide")
    public ProductQaModerationService.StaffQuestion hide(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable long id,
        @RequestBody(required = false) ReasonRequest body
    ) {
        return service.hide(staff.staffId(), id, body == null ? null : body.reason());
    }

    public record AnswerRequest(String answer) {}

    public record ReasonRequest(String reason) {}

    @ExceptionHandler(ProductQaException.class)
    ResponseEntity<Map<String, String>> failed(ProductQaException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }
}
