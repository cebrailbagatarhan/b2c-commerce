package com.harf29.commerce.returns;

import com.harf29.commerce.account.CustomerPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/account/orders/{orderKey}/returns")
public class CustomerReturnController {
    private final ReturnService service;
    public CustomerReturnController(ReturnService service) { this.service=service; }
    @GetMapping public ReturnService.Context list(@AuthenticationPrincipal CustomerPrincipal principal,@PathVariable String orderKey) {
        return service.customer(principal.accountId(),orderKey);
    }
    @PostMapping public ReturnService.ReturnView create(@AuthenticationPrincipal CustomerPrincipal principal,@PathVariable String orderKey,@RequestBody ReturnService.CreateInput input) {
        return service.create(principal.accountId(),orderKey,input);
    }
    @PostMapping("/{returnKey}/withdraw") public ReturnService.ReturnView withdraw(@AuthenticationPrincipal CustomerPrincipal principal,@PathVariable String orderKey,@PathVariable String returnKey,@RequestBody Version input) {
        return service.withdraw(principal.accountId(),orderKey,returnKey,input.version());
    }
    public record Version(Integer version) {}
}
