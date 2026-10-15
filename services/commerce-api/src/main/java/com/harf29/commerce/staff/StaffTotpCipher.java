package com.harf29.commerce.staff;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Encrypts TOTP secrets at rest (AES-256-GCM, random 96-bit nonce, the staff id as associated data
 * so a ciphertext cannot be moved to another account) and derives the key used to hash recovery
 * codes. The key comes from {@code STAFF_TOTP_ENCRYPTION_KEY} (Base64 of 32 bytes).
 *
 * <p>Without a key a production profile ({@code prod}, {@code production}, {@code live}) cannot
 * enrol anybody and refuses to start when {@code STAFF_2FA_REQUIRED_ROLES} is set. Other profiles
 * generate an ephemeral key at startup and log a warning: secrets then become unreadable after a
 * restart, which is acceptable for local runs and tests only.
 */
@Component
public class StaffTotpCipher {
    private static final Logger log = LoggerFactory.getLogger(StaffTotpCipher.class);
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int NONCE_BYTES = 12;
    static final String UNREADABLE =
        "İki adımlı doğrulama verisi okunamıyor (anahtar değişmiş olabilir). Bir yöneticiden 2FA sıfırlamasını isteyin.";

    private final byte[] key;
    private final boolean ephemeral;

    public StaffTotpCipher(StaffProperties properties, Environment environment) {
        boolean production = false;
        for (String profile : environment.getActiveProfiles()) {
            if (PRODUCTION_PROFILES.contains(profile.toLowerCase(java.util.Locale.ROOT))) production = true;
        }
        String configured = properties.getTotpEncryptionKey();
        if (!configured.isEmpty()) {
            this.key = decodeKey(configured);
            this.ephemeral = false;
        } else if (production) {
            if (!properties.requiredRoleSet().isEmpty()) {
                throw new IllegalStateException(
                    "STAFF_2FA_REQUIRED_ROLES is set but STAFF_TOTP_ENCRYPTION_KEY is missing in a production profile.");
            }
            this.key = null;
            this.ephemeral = false;
            log.warn("STAFF_TOTP_ENCRYPTION_KEY is not set: staff two-factor enrolment is unavailable.");
        } else {
            byte[] generated = new byte[32];
            RANDOM.nextBytes(generated);
            this.key = generated;
            this.ephemeral = true;
            log.warn("STAFF_TOTP_ENCRYPTION_KEY is not set: using an ephemeral key. "
                + "Enrolled staff secrets will be unreadable after a restart. Do not use this outside local development.");
        }
    }

    static byte[] decodeKey(String base64) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("STAFF_TOTP_ENCRYPTION_KEY must be Base64 of 32 random bytes.");
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("STAFF_TOTP_ENCRYPTION_KEY must decode to exactly 32 bytes.");
        }
        return decoded;
    }

    public boolean available() {
        return key != null;
    }

    public boolean ephemeral() {
        return ephemeral;
    }

    /** Short, non-reversible identifier of the key; stored to tell "wrong key" from "corrupt data". */
    public String fingerprint() {
        requireKey();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public byte[] encrypt(long staffId, byte[] secret) {
        requireKey();
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad(staffId));
            byte[] encrypted = cipher.doFinal(secret);
            byte[] out = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, out, 0, nonce.length);
            System.arraycopy(encrypted, 0, out, nonce.length, encrypted.length);
            return out;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not encrypt the TOTP secret.", exception);
        }
    }

    /** Throws {@link TwoFactorUnavailableException} when the data was tampered with or the key changed. */
    public byte[] decrypt(long staffId, byte[] stored) {
        requireKey();
        if (stored == null || stored.length <= NONCE_BYTES) {
            throw new TwoFactorUnavailableException(UNREADABLE);
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(stored, 0, NONCE_BYTES)));
            cipher.updateAAD(aad(staffId));
            return cipher.doFinal(stored, NONCE_BYTES, stored.length - NONCE_BYTES);
        } catch (GeneralSecurityException exception) {
            throw new TwoFactorUnavailableException(UNREADABLE);
        }
    }

    /**
     * Keyed hash (HMAC-SHA-256 with a key derived from the encryption key) of a normalized recovery
     * code. Keyed, so a database leak alone cannot be used to brute-force the 50-bit codes offline.
     */
    public String hashRecoveryCode(String normalizedCode) {
        requireKey();
        try {
            Mac derive = Mac.getInstance("HmacSHA256");
            derive.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] subKey = derive.doFinal("staff-recovery-code-v1".getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(subKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(normalizedCode.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void requireKey() {
        if (key == null) throw new TwoFactorUnavailableException();
    }

    private static byte[] aad(long staffId) {
        return ("staff-totp:" + staffId).getBytes(StandardCharsets.UTF_8);
    }

    /** Two-factor storage cannot be used because no encryption key is configured. */
    public static class TwoFactorUnavailableException extends RuntimeException {
        public TwoFactorUnavailableException() {
            super("İki adımlı doğrulama bu ortamda yapılandırılmamış.");
        }

        public TwoFactorUnavailableException(String message) {
            super(message);
        }
    }
}
