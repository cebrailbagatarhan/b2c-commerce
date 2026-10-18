package com.harf29.commerce.salesfeed;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure renderer for the Google Merchant Center product data specification (RSS 2.0 + {@code g:} namespace).
 * No database, no Spring: it only sees {@link FeedRow} public projection values, so it cannot leak anything
 * that is not passed in. Attribute limits follow support.google.com/merchants/answer/7052112
 * (id 50, title 150, description 5000, brand 70, item_group_id 50).
 */
public final class GoogleMerchantFeedBuilder {
    public static final String NS = "http://base.google.com/ns/1.0";
    static final int MAX_ID = 50;
    static final int MAX_TITLE = 150;
    static final int MAX_DESCRIPTION = 5000;
    static final int MAX_BRAND = 70;
    static final int MAX_ADDITIONAL_IMAGES = 10;
    private static final Set<String> COLOR_CODES = Set.of("renk", "color", "colour");
    private static final Set<String> SIZE_CODES = Set.of("beden", "size", "boyut", "numara");

    public record Config(String baseUrl, String storeName, int maxItems, BigDecimal shippingGross, BigDecimal freeShippingThreshold) {}

    private GoogleMerchantFeedBuilder() {}

    public static FeedResult build(List<FeedRow> rows, Config config, Instant now) {
        Map<String, Integer> excluded = new LinkedHashMap<>();
        Map<String, Integer> warnings = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder(Math.max(1024, rows.size() * 1200));
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.append("<rss xmlns:g=\"").append(NS).append("\" version=\"2.0\">\n<channel>\n");
        tag(out, "title", config.storeName());
        tag(out, "link", config.baseUrl() + "/");
        tag(out, "description", config.storeName() + " ürün kataloğu");

        // Variant counts per product are not needed: item_group_id is emitted for every item (one group per product).
        int items = 0;
        boolean truncated = false;
        for (FeedRow row : rows) {
            String reason = exclusionReason(row, config);
            if (reason != null) {
                excluded.merge(reason, 1, Integer::sum);
                continue;
            }
            if (items >= config.maxItems()) {
                truncated = true;
                excluded.merge("MAX_ITEMS_EXCEEDED", 1, Integer::sum);
                continue;
            }
            String gtin = Gtin.normalize(row.barcode());
            if (gtin == null) {
                boolean hasBarcode = row.barcode() != null && !row.barcode().isBlank();
                warnings.merge(hasBarcode ? "INVALID_GTIN" : "MISSING_GTIN", 1, Integer::sum);
            }
            appendItem(out, row, config, gtin);
            items++;
        }
        out.append("</channel>\n</rss>\n");
        byte[] xml = out.toString().getBytes(StandardCharsets.UTF_8);
        return new FeedResult(xml, sha256(xml), now, rows.size(), items, truncated, Map.copyOf(excluded), Map.copyOf(warnings));
    }

    /** First hard rule the row breaks, or null when it can be published. */
    static String exclusionReason(FeedRow row, Config config) {
        if (!"TRY".equals(row.currency())) return "UNSUPPORTED_CURRENCY";
        if (row.saleUnit() != null && Set.of("GRAM", "KG", "LITRE", "METRE").contains(row.saleUnit())) return "UNSUPPORTED_SALE_UNIT";
        if (formatPrice(row.publicPrice()) == null) return "MISSING_PRICE";
        if (row.skuCode() == null || row.skuCode().isBlank()) return "MISSING_SKU";
        if (row.skuCode().codePointCount(0, row.skuCode().length()) > MAX_ID) return "ID_TOO_LONG";
        if (imageUrls(row, config.baseUrl()).isEmpty()) return "MISSING_IMAGE";
        if (clean(row.brand()) == null) return "MISSING_BRAND";
        if (description(row) == null) return "MISSING_DESCRIPTION";
        return null;
    }

    private static void appendItem(StringBuilder out, FeedRow row, Config config, String gtin) {
        List<String> images = imageUrls(row, config.baseUrl());
        out.append("<item>\n");
        g(out, "id", row.skuCode().trim());
        tag(out, "title", title(row));
        tag(out, "description", description(row));
        tag(out, "link", config.baseUrl() + "/urun/" + encodePath(row.productSlug()));
        g(out, "image_link", images.getFirst());
        for (int i = 1; i < images.size() && i <= MAX_ADDITIONAL_IMAGES; i++) g(out, "additional_image_link", images.get(i));
        boolean inStock = row.stockQuantity() != null && row.stockQuantity().compareTo(BigDecimal.ONE) >= 0;
        g(out, "availability", inStock ? "in_stock" : "out_of_stock");
        g(out, "price", formatPrice(row.publicPrice()));
        g(out, "condition", "new");
        g(out, "brand", truncate(clean(row.brand()), MAX_BRAND));
        if (gtin != null) {
            g(out, "gtin", gtin);
        } else {
            // No manufacturer GTIN/MPN known: Google asks for identifier_exists=no rather than invented identifiers.
            g(out, "identifier_exists", "no");
        }
        g(out, "item_group_id", groupId(row.productSlug()));
        for (int i = 0; i < row.optionCodes().size() && i < row.optionLabels().size(); i++) {
            String code = row.optionCodes().get(i) == null ? "" : row.optionCodes().get(i).toLowerCase(Locale.ROOT);
            String label = clean(row.optionLabels().get(i));
            if (label == null) continue;
            if (COLOR_CODES.contains(code)) g(out, "color", truncate(label, 100));
            else if (SIZE_CODES.contains(code)) g(out, "size", truncate(label, 100));
        }
        if (clean(row.categoryPath()) != null) g(out, "product_type", truncate(clean(row.categoryPath()), 750));
        out.append("<g:shipping>");
        g(out, "country", "TR");
        g(out, "service", "Standart");
        g(out, "price", formatMoney(shippingFor(row.publicPrice(), config)));
        out.append("</g:shipping>\n");
        out.append("</item>\n");
    }

    private static BigDecimal shippingFor(BigDecimal price, Config config) {
        BigDecimal threshold = config.freeShippingThreshold();
        if (threshold != null && threshold.signum() > 0 && price.compareTo(threshold) >= 0) return BigDecimal.ZERO;
        return config.shippingGross() == null ? BigDecimal.ZERO : config.shippingGross();
    }

    /** "123.45 TRY"; null for missing, zero or negative prices (Google rejects 0). Locale independent. */
    public static String formatPrice(BigDecimal price) {
        if (price == null) return null;
        BigDecimal scaled = price.setScale(2, RoundingMode.HALF_UP);
        return scaled.signum() <= 0 ? null : scaled.toPlainString() + " TRY";
    }

    /** Like {@link #formatPrice} but zero is allowed (free shipping). */
    static String formatMoney(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString() + " TRY";
    }

    static String title(FeedRow row) {
        StringBuilder title = new StringBuilder(clean(row.productName()) == null ? "" : clean(row.productName()));
        for (String label : row.optionLabels()) {
            String value = clean(label);
            if (value != null && !title.toString().toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT))) {
                title.append(" - ").append(value);
            }
        }
        return truncate(title.toString(), MAX_TITLE);
    }

    static String description(FeedRow row) {
        if (row.description() == null) return null;
        String text = row.description().replaceAll("<[^>]*>", " ");
        text = clean(text);
        return text == null ? null : truncate(text, MAX_DESCRIPTION);
    }

    /** Sku images win; otherwise product images. Relative paths resolve against the public base URL. */
    static List<String> imageUrls(FeedRow row, String baseUrl) {
        List<String> source = row.skuImages() != null && !row.skuImages().isEmpty() ? row.skuImages() : row.productImages();
        Set<String> urls = new LinkedHashSet<>();
        if (source != null) {
            for (String raw : source) {
                String url = raw == null ? "" : raw.trim();
                if (url.isEmpty() || url.chars().anyMatch(c -> c <= 0x20 || c == 0x7f)) continue;
                if (url.regionMatches(true, 0, "https://", 0, 8) || url.regionMatches(true, 0, "http://", 0, 7)) urls.add(url);
                else if (url.startsWith("/") && !url.startsWith("//")) urls.add(baseUrl + url);
            }
        }
        return new ArrayList<>(urls);
    }

    /** Group id shared by every variant of a product; slugs longer than 50 chars are shortened deterministically. */
    static String groupId(String slug) {
        if (slug.length() <= MAX_ID) return slug;
        return slug.substring(0, MAX_ID - 9) + "-" + sha256(slug.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
    }

    private static String encodePath(String segment) {
        return java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Collapses whitespace, trims; null when nothing remains. */
    private static String clean(String value) {
        if (value == null) return null;
        StringBuilder valid = new StringBuilder(value.length());
        value.codePoints().filter(GoogleMerchantFeedBuilder::validXmlChar).forEach(valid::appendCodePoint);
        String text = valid.toString().replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value == null) return null;
        if (value.codePointCount(0, value.length()) <= maxCodePoints) return value;
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints)).trim();
    }

    private static void g(StringBuilder out, String name, String value) { tag(out, "g:" + name, value); }

    private static void tag(StringBuilder out, String name, String value) {
        out.append('<').append(name).append('>');
        escape(out, value == null ? "" : value);
        out.append("</").append(name).append(">\n");
    }

    /** XML 1.0 text escaping; characters that cannot appear in XML 1.0 at all are dropped. */
    static void escape(StringBuilder out, String value) {
        value.codePoints().forEach(cp -> {
            switch (cp) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> {
                    if (validXmlChar(cp)) out.appendCodePoint(cp);
                }
            }
        });
    }

    private static boolean validXmlChar(int cp) {
        return cp == 0x9 || cp == 0xA || cp == 0xD || (cp >= 0x20 && cp <= 0xD7FF)
            || (cp >= 0xE000 && cp <= 0xFFFD) || (cp >= 0x10000 && cp <= 0x10FFFF);
    }

    static String sha256(byte[] data) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
