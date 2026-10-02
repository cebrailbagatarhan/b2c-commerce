package com.harf29.commerce.orderops;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class OperationInput {
    private OperationInput() {}
    public static String text(String value, int max, boolean required) {
        String result = value == null ? "" : value.strip();
        if ((required && result.isEmpty()) || result.length() > max || result.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'))
            throw bad("Alan boş, çok uzun veya geçersiz karakter içeriyor.");
        return result;
    }
    public static String key(String value) {
        if (value == null || !value.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")) throw bad("İstek anahtarı geçersiz.");
        return value.toLowerCase(java.util.Locale.ROOT);
    }
    public static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    public static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    public static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Kayıt bulunamadı."); }
}
