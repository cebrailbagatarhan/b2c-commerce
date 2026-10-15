package com.harf29.commerce.staff;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Time-based one-time passwords (RFC 6238 on top of HOTP, RFC 4226) and the small Base32 codec
 * (RFC 4648) authenticator apps expect. Deliberately tiny and dependency free; it is checked against
 * the RFC test vectors in {@code TotpTests}.
 *
 * <p>The default parameters (HMAC-SHA1, 6 digits, 30 s) are the ones every authenticator app
 * supports; they are what the {@code otpauth://} URI advertises.
 */
public final class Totp {
    public static final int PERIOD_SECONDS = 30;
    public static final int DIGITS = 6;
    public static final int SECRET_BYTES = 20;

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();

    private Totp() {}

    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    public static long stepAt(long epochSeconds) {
        return Math.floorDiv(epochSeconds, (long) PERIOD_SECONDS);
    }

    /** HOTP value for the given counter, truncated to {@code digits} decimal digits. */
    public static String code(byte[] secret, long counter, int digits, String hmacAlgorithm) {
        try {
            Mac mac = Mac.getInstance(hmacAlgorithm);
            mac.init(new SecretKeySpec(secret, hmacAlgorithm));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
            long modulus = 1;
            for (int i = 0; i < digits; i++) modulus *= 10;
            String value = Long.toString(binary % modulus);
            return "0".repeat(digits - value.length()) + value;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TOTP is unavailable", exception);
        }
    }

    public static String code(byte[] secret, long step) {
        return code(secret, step, DIGITS, "HmacSHA1");
    }

    /**
     * Returns the time step whose code equals {@code submitted}, looking at {@code currentStep}
     * and {@code window} steps either side (clock drift), or -1 when none matches. All candidate
     * steps are compared in constant time and none is skipped, so timing does not reveal which
     * step matched. Replay protection (a step may be used once) is the caller's job.
     */
    public static long matchingStep(byte[] secret, String submitted, long currentStep, int window) {
        if (submitted == null || submitted.length() != DIGITS) return -1;
        for (int i = 0; i < submitted.length(); i++) {
            if (submitted.charAt(i) < '0' || submitted.charAt(i) > '9') return -1;
        }
        byte[] given = submitted.getBytes(StandardCharsets.US_ASCII);
        long match = -1;
        for (long step = currentStep - window; step <= currentStep + window; step++) {
            if (step < 0) continue;
            byte[] expected = code(secret, step).getBytes(StandardCharsets.US_ASCII);
            if (MessageDigest.isEqual(expected, given) && match < 0) match = step;
        }
        return match;
    }

    public static String base32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                out.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) out.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        return out.toString();
    }

    /** Decodes unpadded or padded Base32, ignoring case, spaces and hyphens. */
    public static byte[] fromBase32(String text) {
        String clean = text.replace(" ", "").replace("-", "").replace("=", "")
            .toUpperCase(java.util.Locale.ROOT);
        ByteBuffer out = ByteBuffer.allocate(clean.length() * 5 / 8 + 1);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < clean.length(); i++) {
            int value = BASE32.indexOf(clean.charAt(i));
            if (value < 0) throw new IllegalArgumentException("Invalid Base32 character");
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                out.put((byte) ((buffer >> (bits - 8)) & 0xff));
                bits -= 8;
            }
        }
        byte[] result = new byte[out.position()];
        out.flip();
        out.get(result);
        return result;
    }

    /** {@code otpauth://totp/Issuer:account?secret=...&issuer=Issuer} as the Key URI Format describes. */
    public static String otpauthUri(String issuer, String account, byte[] secret) {
        String label = encode(issuer) + ":" + encode(account);
        return "otpauth://totp/" + label
            + "?secret=" + base32(secret)
            + "&issuer=" + encode(issuer)
            + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
