package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.staff.StaffPrincipal;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class CatalogMediaController {
    private final CatalogMediaService media;

    public CatalogMediaController(CatalogMediaService media) {
        this.media = media;
    }

    @GetMapping("/api/v1/admin/catalog/products/{productId}/media")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<CatalogMediaService.MediaRow> list(@PathVariable long productId) {
        return media.list(productId);
    }

    @PostMapping(
        value = "/api/v1/admin/catalog/products/{productId}/media",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public CatalogMediaService.MediaRow upload(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,
        @RequestPart("file") MultipartFile file,
        @RequestParam String kind,
        @RequestParam(defaultValue = "0") int sortOrder,
        @RequestParam(required = false) String altText
    ) {
        return media.upload(principal.staffId(), productId, file, kind, sortOrder, altText);
    }

    @GetMapping("/api/v1/admin/catalog/media-match")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<CatalogMediaService.Match> match(@RequestParam String code,@RequestParam String type) { return media.match(code,type); }

    @PostMapping(value="/api/v1/admin/catalog/products/{productId}/media/append",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public CatalogMediaService.MediaRow append(@AuthenticationPrincipal StaffPrincipal staff,@PathVariable long productId,
        @RequestPart("file") MultipartFile file,@RequestParam java.util.UUID uploadKey,@RequestParam(required=false) String altText) {
        return media.append(staff.staffId(),productId,file,uploadKey,altText);
    }
    @org.springframework.web.bind.annotation.PutMapping("/api/v1/admin/catalog/products/{productId}/media/order")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<CatalogMediaService.MediaRow> reorder(@AuthenticationPrincipal StaffPrincipal staff,@PathVariable long productId,
        @org.springframework.web.bind.annotation.RequestBody CatalogMediaService.Reorder input) {
        return media.reorder(staff.staffId(),productId,input);
    }

    @DeleteMapping("/api/v1/admin/catalog/media/{mediaId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public ResponseEntity<Void> delete(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long mediaId
    ) {
        media.delete(principal.staffId(), mediaId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/catalog/media/{mediaId}")
    public ResponseEntity<byte[]> read(@PathVariable long mediaId) {
        CatalogMediaService.StoredMedia stored = media.read(mediaId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, stored.contentType())
            .cacheControl(CacheControl.maxAge(Duration.ofHours(6)).cachePublic())
            .contentLength(stored.byteSize())
            .body(stored.content());
    }
}
