package com.harf29.commerce.orderops;

import com.harf29.commerce.staff.StaffPrincipal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
public class AdminOrderDetailController {
    private final OrderOperationsService service;
    public AdminOrderDetailController(OrderOperationsService service) { this.service=service; }
    @GetMapping("/order-search") public OrderOperationsService.Page search(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,@RequestParam(defaultValue="0") int page) {
        return service.search(q,status,from,to,page);
    }
    @GetMapping("/orders/{orderKey}") public OrderOperationsService.Detail get(@PathVariable String orderKey) { return service.get(orderKey); }
    @PostMapping("/orders/{orderKey}/notes") public OrderOperationsService.Note note(@AuthenticationPrincipal StaffPrincipal principal,@PathVariable String orderKey,@RequestBody OrderOperationsService.NoteInput input) {
        return service.note(orderKey,principal.staffId(),input);
    }
    @PostMapping("/orders/{orderKey}/assignment") public OrderOperationsService.Assignment assign(@AuthenticationPrincipal StaffPrincipal principal,@PathVariable String orderKey,@RequestBody OrderOperationsService.AssignmentInput input) {
        return service.assign(orderKey,principal.staffId(),input);
    }
}
