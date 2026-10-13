package com.harf29.commerce.account;

/**
 * Reduces a User-Agent header to a coarse "Browser · OS" label for the session list.
 * The raw header is never stored (it can be used for fingerprinting).
 */
public final class UserAgentSummary {
    private UserAgentSummary() {}

    public static String of(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Bilinmeyen cihaz";
        String ua = userAgent.length() > 400 ? userAgent.substring(0, 400) : userAgent;
        String browser;
        if (ua.contains("Edg/") || ua.contains("EdgA/") || ua.contains("EdgiOS/")) browser = "Edge";
        else if (ua.contains("OPR/") || ua.contains("Opera")) browser = "Opera";
        else if (ua.contains("SamsungBrowser")) browser = "Samsung Internet";
        else if (ua.contains("Firefox/") || ua.contains("FxiOS/")) browser = "Firefox";
        else if (ua.contains("Chrome/") || ua.contains("CriOS/")) browser = "Chrome";
        else if (ua.contains("Safari/")) browser = "Safari";
        else browser = "Tarayıcı";

        String os;
        if (ua.contains("Windows")) os = "Windows";
        else if (ua.contains("Android")) os = "Android";
        else if (ua.contains("iPhone") || ua.contains("iPad") || ua.contains("iPod")) os = "iOS";
        else if (ua.contains("Mac OS X") || ua.contains("Macintosh")) os = "macOS";
        else if (ua.contains("CrOS")) os = "ChromeOS";
        else if (ua.contains("Linux")) os = "Linux";
        else os = "Bilinmeyen sistem";
        return browser + " · " + os;
    }
}
