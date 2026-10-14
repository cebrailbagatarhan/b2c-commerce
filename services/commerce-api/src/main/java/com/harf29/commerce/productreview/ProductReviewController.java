package com.harf29.commerce.productreview;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.AccountRateLimitResponses;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public reviews and ratings (permitAll under /catalog) and the logged-in customer's own reviews. */
@RestController
@RequestMapping("/api/v1")
public class ProductReviewController {
    private final ProductReviewService service;
    private final ClientAddressResolver clientAddresses;

    public ProductReviewController(ProductReviewService service, ClientAddressResolver clientAddresses) {
        this.service = service;
        this.clientAddresses = clientAddresses;
    }

    @GetMapping("/catalog/products/{slug}/reviews")
    public ResponseEntity<ProductReviewService.PublicPage> publicList(
        @PathVariable String slug,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "10") int size
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
            .body(service.publicList(slug, page, size));
    }

    /** Ratings for product cards: only products with at least one counted review are returned. */
    @GetMapping("/catalog/ratings")
    public ResponseEntity<RatingsResponse> ratings(@RequestParam(defaultValue = "") List<String> slugs) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
            .body(new RatingsResponse(service.ratings(slugs)));
    }

    @GetMapping("/account/product-reviews")
    public ResponseEntity<ProductReviewService.MinePage> mine(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.mine(principal.accountId(), page, size));
    }

    @GetMapping("/account/product-reviews/awaiting")
    public ResponseEntity<AwaitingResponse> awaiting(@AuthenticationPrincipal CustomerPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new AwaitingResponse(service.awaiting(principal.accountId())));
    }

    @PostMapping("/account/product-reviews")
    public ResponseEntity<ProductReviewService.MyReview> submit(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody SubmitRequest body,
        HttpServletRequest http
    ) {
        ProductReviewService.SubmitResult result = service.submit(
            principal.accountId(), clientAddresses.resolve(http),
            body.productSlug(), body.rating(), body.title(), body.body(), body.clientRequestId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
            .cacheControl(CacheControl.noStore()).body(result.review());
    }

    public record SubmitRequest(String productSlug, Integer rating, String title, String body, String clientRequestId) {}

    public record RatingsResponse(List<ProductReviewService.ProductRating> items) {}

    public record AwaitingResponse(List<ProductReviewService.PendingProduct> items) {}

    @ExceptionHandler(ProductReviewException.class)
    ResponseEntity<Map<String, String>> failed(ProductReviewException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }
}
