package com.harf29.commerce.catalog.admin;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = {AdminCatalogImportController.class, AdminCatalogController.class, AdminVariantController.class, CatalogMediaController.class, com.harf29.commerce.editorial.EditorialController.class})
public class AdminCatalogErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> domain(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason() == null ? "Katalog işlemi yapılamadı." : error.getReason()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> conflict(DataIntegrityViolationException error) {
        // PostgreSQL remains the race-safe uniqueness authority. Never expose SQL or row contents.
        return ResponseEntity.status(409).body(Map.of("error", "Ürün kaydedilemedi. SKU, ürün slug veya marka slug başka kayıtta kullanılıyor olabilir; alanları kontrol edin."));
    }
}
