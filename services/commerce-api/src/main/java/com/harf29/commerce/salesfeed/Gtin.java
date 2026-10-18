package com.harf29.commerce.salesfeed;

/** GS1 GTIN validation (GTIN-8, UPC-A/GTIN-12, EAN-13/GTIN-13, GTIN-14) by length and mod-10 check digit. */
public final class Gtin {
    private Gtin() {}

    /** Returns the digits-only GTIN when the value is a valid GTIN, otherwise null. Internal barcodes yield null. */
    public static String normalize(String value) {
        if (value == null) return null;
        String digits = value.replaceAll("[\\s-]", "");
        int length = digits.length();
        if (length != 8 && length != 12 && length != 13 && length != 14) return null;
        for (int i = 0; i < length; i++) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        if (digits.chars().allMatch(c -> c == '0')) return null;
        int sum = 0;
        // From the digit left of the check digit, weights alternate 3,1,3,1...
        for (int i = length - 2, weight = 3; i >= 0; i--, weight = weight == 3 ? 1 : 3) {
            sum += (digits.charAt(i) - '0') * weight;
        }
        int check = (10 - (sum % 10)) % 10;
        return check == digits.charAt(length - 1) - '0' ? digits : null;
    }
}
