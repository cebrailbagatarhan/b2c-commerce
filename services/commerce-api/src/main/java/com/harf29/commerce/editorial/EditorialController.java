package com.harf29.commerce.editorial;

import com.harf29.commerce.catalog.admin.CatalogMediaService;
import com.harf29.commerce.staff.StaffPrincipal;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class EditorialController {
    private final EditorialService service;
    public EditorialController(EditorialService service) { this.service=service; }
    @GetMapping("/api/v1/admin/editorial") @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public EditorialService.State state() { return service.state(); }
    @PutMapping("/api/v1/admin/editorial") @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public EditorialService.State save(@AuthenticationPrincipal StaffPrincipal staff,@RequestBody EditorialService.Save input) { return service.save(staff.staffId(),input); }
    @PostMapping("/api/v1/admin/editorial/publish") @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public EditorialService.State publish(@AuthenticationPrincipal StaffPrincipal staff,@RequestBody EditorialService.Version input) { return service.publish(staff.staffId(),input); }
    @PostMapping(value="/api/v1/admin/editorial/assets",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public EditorialService.Asset upload(@AuthenticationPrincipal StaffPrincipal staff,@RequestPart("file") MultipartFile file) { return service.upload(staff.staffId(),file); }
    @GetMapping("/api/v1/admin/editorial/assets/{id}") @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public ResponseEntity<byte[]> preview(@PathVariable long id) { return image(service.read(id,true)); }
    @GetMapping("/api/v1/catalog/editorial")
    public ResponseEntity<EditorialService.Document> published() { var document = service.published(); return document == null ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build() : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(document); }
    @GetMapping("/api/v1/catalog/editorial/assets/{id}")
    public ResponseEntity<byte[]> publicImage(@PathVariable long id) { return image(service.read(id,false)); }
    private ResponseEntity<byte[]> image(CatalogMediaService.StoredMedia image) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType())).contentLength(image.byteSize()).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(image.content());
    }
}
