package com.harf29.commerce.productreview;

import com.harf29.commerce.productqa.ProductQaRules;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Pure rules for product reviews: rating, free text checks (same filters as Q&A) and averages. */
public final class ProductReviewRules {
    public static final int TITLE_MIN = 3;
    public static final int TITLE_MAX = 120;
    public static final int BODY_MIN = 10;
    public static final int BODY_MAX = 2000;
    public static final int REPLY_MIN = 2;
    public static final int REPLY_MAX = 1000;
    public static final int REASON_MAX = 300;
    public static final String STORE_AUTHOR = "29 Harf AVM";
    public static final String ANONYMOUS_REVIEWER = ProductQaRules.ANONYMOUS_ASKER;

    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final Pattern LETTERS = Pattern.compile("\\p{L}");

    private ProductReviewRules() {}

    public static String requestId(String value) {
        String id = value == null ? "" : value.trim();
        if (!REQUEST_ID.matcher(id).matches()) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST, "Geçersiz istek numarası.");
        }
        return id;
    }

    public static int rating(Integer value) {
        if (value == null || value < 1 || value > 5) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST, "Puan 1 ile 5 arasında olmalı.");
        }
        return value;
    }

    /** Optional title: null when blank. */
    public static String title(String raw) {
        String text = ProductQaRules.normaliseText(raw);
        if (text.isEmpty()) return null;
        if (text.length() < TITLE_MIN || text.length() > TITLE_MAX) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST,
                "Başlık " + TITLE_MIN + " ile " + TITLE_MAX + " karakter arasında olmalı.");
        }
        return checked(text, "Başlıkta");
    }

    /** Optional review text: null when blank. */
    public static String body(String raw) {
        String text = ProductQaRules.normaliseText(raw);
        if (text.isEmpty()) return null;
        if (text.length() < BODY_MIN) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST,
                "Yorumun en az " + BODY_MIN + " karakter olmalı ya da boş bırakılmalı.");
        }
        if (text.length() > BODY_MAX) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST,
                "Yorumun en fazla " + BODY_MAX + " karakter olabilir.");
        }
        if (LETTERS.matcher(text).results().count() < 5) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST, "Lütfen yorumunu açık bir cümleyle yaz.");
        }
        return checked(text, "Yorumunda");
    }

    public static String reply(String raw) {
        String text = ProductQaRules.normaliseText(raw);
        if (text.length() < REPLY_MIN || text.length() > REPLY_MAX) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST,
                "Yanıt " + REPLY_MIN + " ile " + REPLY_MAX + " karakter arasında olmalı.");
        }
        return text;
    }

    public static String reason(String raw, boolean required) {
        String text = raw == null ? "" : ProductQaRules.normaliseText(raw);
        if (text.isEmpty()) {
            if (required) throw new ProductReviewException(HttpStatus.BAD_REQUEST, "Gerekçe zorunlu.");
            return null;
        }
        if (text.length() > REASON_MAX) {
            throw new ProductReviewException(HttpStatus.BAD_REQUEST,
                "Gerekçe en fazla " + REASON_MAX + " karakter olabilir.");
        }
        return text;
    }

    private static String checked(String text, String where) {
        String problem = ProductQaRules.contactProblem(text);
        if (problem == null) return text;
        throw new ProductReviewException(HttpStatus.BAD_REQUEST, switch (problem) {
            case "URL" -> where + " web adresi veya bağlantı olamaz. Lütfen bağlantıyı kaldır.";
            case "EMAIL" -> where + " e-posta adresi olamaz. Kişisel bilgilerini paylaşma.";
            default -> where + " telefon numarası olamaz. Kişisel bilgilerini paylaşma.";
        });
    }

    /** Mean of ratings rounded half-up to one decimal ("4.5"); null when there is no rating. */
    public static BigDecimal average(long ratingSum, long count) {
        if (count <= 0) return null;
        return BigDecimal.valueOf(ratingSum).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
    }
}
