package com.harf29.commerce.fulfilment;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/fulfilment")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE','SUPPORT')")
public class FulfilmentController {
    private static final String WRITE = "hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE')";
    private final FulfilmentService service;
    private final PickListService pickLists;
    public FulfilmentController(FulfilmentService service, PickListService pickLists) { this.service = service; this.pickLists = pickLists; }

    @GetMapping("/queue")
    public FulfilmentService.Queue queue(@AuthenticationPrincipal StaffPrincipal staff, @RequestParam(defaultValue = "") String status,
        @RequestParam(defaultValue = "") String assignee, @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page) {
        return service.queue(status, assignee, q, page, staff.staffId());
    }
    @GetMapping("/orders/{orderKey}")
    public FulfilmentService.TaskView get(@PathVariable String orderKey) { return service.get(orderKey); }

    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/claim")
    public FulfilmentService.TaskView claim(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @RequestBody FulfilmentService.VersionInput in) {
        return service.claim(orderKey, staff, in == null ? null : in.version());
    }
    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/release")
    public FulfilmentService.TaskView release(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @RequestBody FulfilmentService.VersionInput in) {
        return service.release(orderKey, staff, in == null ? null : in.version());
    }
    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/scan")
    public FulfilmentService.ScanResult scan(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @RequestBody FulfilmentService.ScanInput in) {
        return service.scan(orderKey, staff.staffId(), in);
    }
    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/scans/{scanId}/void")
    public FulfilmentService.TaskView voidScan(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @PathVariable long scanId) {
        return service.voidScan(orderKey, staff.staffId(), scanId);
    }
    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/complete-pick")
    public FulfilmentService.TaskView complete(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @RequestBody FulfilmentService.VersionInput in) {
        return service.completePick(orderKey, staff.staffId(), in == null ? null : in.version());
    }
    @PreAuthorize(WRITE) @PostMapping("/orders/{orderKey}/pack")
    public FulfilmentService.TaskView pack(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @RequestBody FulfilmentService.VersionInput in) {
        return service.pack(orderKey, staff.staffId(), in == null ? null : in.version());
    }

    @GetMapping("/pick-lists")
    public List<PickListService.ListRow> lists() { return pickLists.recent(); }
    @GetMapping("/pick-lists/{listKey}")
    public PickListService.PickList list(@PathVariable String listKey) { return pickLists.get(listKey); }
    @PreAuthorize(WRITE) @PostMapping("/pick-lists")
    public PickListService.Created create(@AuthenticationPrincipal StaffPrincipal staff, @RequestBody PickListService.CreateInput in) {
        return pickLists.create(staff.staffId(), in);
    }

    @RestControllerAdvice(assignableTypes = {FulfilmentController.class, BulkOperationsController.class})
    public static class Errors {
        @ExceptionHandler(ResponseStatusException.class)
        public ResponseEntity<Map<String, String>> domain(ResponseStatusException error) {
            return ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
        }
    }
}
