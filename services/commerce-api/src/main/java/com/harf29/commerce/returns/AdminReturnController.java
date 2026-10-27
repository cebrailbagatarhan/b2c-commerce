package com.harf29.commerce.returns;

import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/returns")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
public class AdminReturnController {
    private final ReturnService service;
    public AdminReturnController(ReturnService service) { this.service=service; }
    @GetMapping public ReturnService.Queue list(@RequestParam(defaultValue="") String status,@RequestParam(defaultValue="0") int page) { return service.queue(status,page); }
    @GetMapping("/{returnKey}") public ReturnService.ReturnView get(@PathVariable String returnKey) { return service.get(returnKey); }
    @PostMapping("/{returnKey}/transition") public ReturnService.ReturnView transition(@AuthenticationPrincipal StaffPrincipal principal,@PathVariable String returnKey,@RequestBody ReturnService.Transition input) {
        return service.transition(returnKey,input,principal.staffId());
    }
}
