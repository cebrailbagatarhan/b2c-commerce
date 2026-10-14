package com.harf29.commerce.mail;

public final class MailAddresses {
    private MailAddresses() {}

    /** "alice@example.test" becomes "a***@example.test". */
    public static String mask(String email) {
        if (email == null || email.isBlank()) return "";
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }
}
