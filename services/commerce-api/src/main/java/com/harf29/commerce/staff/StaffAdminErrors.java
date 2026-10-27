package com.harf29.commerce.staff;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = StaffAdminController.class)
public class StaffAdminErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> domain(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
            .body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
    }

    @ExceptionHandler(StaffTotpCipher.TwoFactorUnavailableException.class)
    ResponseEntity<Map<String, String>> twoFactorUnavailable(StaffTotpCipher.TwoFactorUnavailableException error) {
        return ResponseEntity.status(503).body(Map.of("error", error.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> conflict(DataIntegrityViolationException error) {
        // Never expose SQL; the unique index is the race-safe authority for e-mail uniqueness.
        return ResponseEntity.status(409)
            .body(Map.of("error", "Bu e-posta ile kayıtlı bir personel var."));
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> unreadable() {
        return ResponseEntity.badRequest().body(Map.of("error", "Geçersiz istek gövdesi."));
    }
}
