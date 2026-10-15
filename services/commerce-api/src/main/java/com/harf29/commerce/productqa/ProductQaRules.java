package com.harf29.commerce.productqa;

import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Pure rules: question text checks, request id format and KVKK-safe name masking. */
public final class ProductQaRules {
    public static final int QUESTION_MIN = 10;
    public static final int QUESTION_MAX = 1000;
    public static final int ANSWER_MIN = 2;
    public static final int ANSWER_MAX = 2000;
    public static final int REASON_MAX = 300;
    public static final String STAFF_AUTHOR = "29 Harf AVM";
    public static final String ANONYMOUS_ASKER = "Müşteri";

    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final Pattern URL = Pattern.compile(
        "(?i)(https?://|ftp://|www\\.|\\b[a-z0-9-]+\\.(com|net|org|info|biz|ru|tr|io|co|me|xyz|shop|site|online|link|ly|app|store|click|top)\\b)");
    private static final Pattern EMAIL = Pattern.compile("(?i)[^\\s@]+\\s*(@|\\(at\\)|\\[at\\])\\s*[^\\s@]+");
    // Nine or more digits, optionally separated by spaces, dots, dashes or parentheses.
    private static final Pattern PHONE = Pattern.compile("(?:\\+?\\d[\\s().-]*){9,}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");
    private static final Pattern LETTERS = Pattern.compile("\\p{L}");

    private ProductQaRules() {}

    public static String requestId(String value) {
        String id = value == null ? "" : value.trim();
        if (!REQUEST_ID.matcher(id).matches()) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Geçersiz istek numarası.");
        }
        return id;
    }

    /** Normalised question text, or a ProductQaException carrying a clear Turkish message. */
    public static String question(String raw) {
        String text = normalise(raw);
        if (text.length() < QUESTION_MIN) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Sorun en az " + QUESTION_MIN + " karakter olmalı.");
        }
        if (text.length() > QUESTION_MAX) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Sorun en fazla " + QUESTION_MAX + " karakter olabilir.");
        }
        if (URL.matcher(text).find()) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST,
                "Sorunda web adresi veya bağlantı olamaz. Lütfen bağlantıyı kaldır.");
        }
        if (EMAIL.matcher(text).find()) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST,
                "Sorunda e-posta adresi olamaz. Kişisel bilgilerini paylaşma.");
        }
        if (PHONE.matcher(text).find()) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST,
                "Sorunda telefon numarası olamaz. Kişisel bilgilerini paylaşma.");
        }
        long letters = LETTERS.matcher(text).results().count();
        if (letters < 5) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Lütfen sorunu açık bir cümleyle yaz.");
        }
        return text;
    }

    /**
     * Shared content filter (used by product reviews as well): "URL", "EMAIL" or "PHONE" when the
     * normalised text carries a link, e-mail address or phone number, otherwise null.
     */
    public static String contactProblem(String normalisedText) {
        if (URL.matcher(normalisedText).find()) return "URL";
        if (EMAIL.matcher(normalisedText).find()) return "EMAIL";
        if (PHONE.matcher(normalisedText).find()) return "PHONE";
        return null;
    }

    /** Collapses control characters and whitespace; same normalisation as questions. */
    public static String normaliseText(String raw) {
        return normalise(raw);
    }

    public static String answer(String raw) {
        String text = normalise(raw);
        if (text.length() < ANSWER_MIN || text.length() > ANSWER_MAX) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST,
                "Cevap " + ANSWER_MIN + " ile " + ANSWER_MAX + " karakter arasında olmalı.");
        }
        return text;
    }

    public static String reason(String raw, boolean required) {
        String text = raw == null ? "" : normalise(raw);
        if (text.isEmpty()) {
            if (required) throw new ProductQaException(HttpStatus.BAD_REQUEST, "Gerekçe zorunlu.");
            return null;
        }
        if (text.length() > REASON_MAX) {
            throw new ProductQaException(HttpStatus.BAD_REQUEST, "Gerekçe en fazla " + REASON_MAX + " karakter olabilir.");
        }
        return text;
    }

    /** "Ayşe Yılmaz" -> "A*** Y."; single name -> "A***"; unknown -> "Müşteri". */
    public static String maskName(String fullName) {
        if (fullName == null || fullName.isBlank()) return ANONYMOUS_ASKER;
        String[] parts = fullName.trim().split("\\s+");
        String first = initial(parts[0]);
        if (first == null) return ANONYMOUS_ASKER;
        if (parts.length == 1) return first + "***";
        String last = initial(parts[parts.length - 1]);
        return last == null ? first + "***" : first + "*** " + last + ".";
    }

    private static String initial(String part) {
        if (part.isEmpty()) return null;
        int cp = part.codePointAt(0);
        if (!Character.isLetter(cp)) return null;
        return new String(Character.toChars(cp)).toUpperCase(Locale.forLanguageTag("tr"));
    }

    private static String normalise(String raw) {
        if (raw == null) return "";
        return CONTROL.matcher(raw).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }
}
