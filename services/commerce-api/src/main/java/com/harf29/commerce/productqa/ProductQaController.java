package com.harf29.commerce.productqa;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.AccountRateLimitResponses;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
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

/** Public published list (permitAll under /catalog) and the logged-in customer's own questions. */
@RestController
@RequestMapping("/api/v1")
public class ProductQaController {
    private final ProductQaService service;
    private final ClientAddressResolver clientAddresses;

    public ProductQaController(ProductQaService service, ClientAddressResolver clientAddresses) {
        this.service = service;
        this.clientAddresses = clientAddresses;
    }

    @GetMapping("/catalog/products/{slug}/questions")
    public ResponseEntity<ProductQaService.PublicPage> publicList(
        @PathVariable String slug,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "10") int size
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
            .body(service.publicList(slug, page, size));
    }

    @GetMapping("/account/product-questions")
    public ResponseEntity<ProductQaService.MinePage> mine(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.mine(principal.accountId(), page, size));
    }

    @PostMapping("/account/product-questions")
    public ResponseEntity<ProductQaService.MyQuestion> ask(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody AskRequest body,
        HttpServletRequest http
    ) {
        ProductQaService.AskResult result = service.ask(
            principal.accountId(), clientAddresses.resolve(http),
            body.productSlug(), body.question(), body.clientRequestId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
            .cacheControl(CacheControl.noStore()).body(result.question());
    }

    public record AskRequest(String productSlug, String question, String clientRequestId) {}

    @ExceptionHandler(ProductQaException.class)
    ResponseEntity<Map<String, String>> failed(ProductQaException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }
}
