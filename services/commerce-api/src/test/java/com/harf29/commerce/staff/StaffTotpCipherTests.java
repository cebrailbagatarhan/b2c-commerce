package com.harf29.commerce.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class StaffTotpCipherTests {
    private static final String KEY_A = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String KEY_B = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    private static StaffTotpCipher cipher(String key, String... profiles) {
        StaffProperties properties = new StaffProperties();
        properties.setTotpEncryptionKey(key);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return new StaffTotpCipher(properties, environment);
    }

    @Test
    void roundTripsAndNeverStoresPlaintext() {
        StaffTotpCipher cipher = cipher(KEY_A);
        byte[] secret = Totp.newSecret();
        byte[] stored = cipher.encrypt(7, secret);
        assertThat(cipher.decrypt(7, stored)).isEqualTo(secret);
        assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1))
            .doesNotContain(new String(secret, java.nio.charset.StandardCharsets.ISO_8859_1));
        // Fresh nonce each time.
        assertThat(cipher.encrypt(7, secret)).isNotEqualTo(stored);
    }

    @Test
    void ciphertextIsBoundToTheAccountAndTheKeyAndDetectsTampering() {
        StaffTotpCipher cipher = cipher(KEY_A);
        byte[] stored = cipher.encrypt(7, Totp.newSecret());
        assertThatThrownBy(() -> cipher.decrypt(8, stored)).isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        assertThatThrownBy(() -> cipher(KEY_B).decrypt(7, stored)).isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        byte[] tampered = stored.clone();
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(7, tampered)).isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        assertThat(cipher(KEY_A).fingerprint()).isEqualTo(cipher.fingerprint()).isNotEqualTo(cipher(KEY_B).fingerprint());
    }

    @Test
    void recoveryHashesAreKeyedAndStable() {
        assertThat(cipher(KEY_A).hashRecoveryCode("ABCDE23456")).hasSize(64)
            .isEqualTo(cipher(KEY_A).hashRecoveryCode("ABCDE23456"))
            .isNotEqualTo(cipher(KEY_B).hashRecoveryCode("ABCDE23456"))
            .isNotEqualTo(cipher(KEY_A).hashRecoveryCode("ABCDE23457"));
    }

    @Test
    void rejectsMalformedKeys() {
        assertThatThrownBy(() -> cipher("not base64 !!")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher(Base64.getEncoder().encodeToString(new byte[16])))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void developmentGeneratesAnEphemeralKeyButProductionDoesNot() {
        StaffTotpCipher dev = cipher("");
        assertThat(dev.available()).isTrue();
        assertThat(dev.ephemeral()).isTrue();
        byte[] stored = dev.encrypt(1, Totp.newSecret());
        // A second instance gets a different ephemeral key: secrets do not survive a restart.
        assertThatThrownBy(() -> cipher("").decrypt(1, stored)).isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);

        StaffTotpCipher production = cipher("", "production");
        assertThat(production.available()).isFalse();
        assertThatThrownBy(() -> production.encrypt(1, new byte[20]))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        assertThat(cipher(KEY_A, "production").available()).isTrue();
        assertThat(cipher(KEY_A, "production").ephemeral()).isFalse();
    }

    @Test
    void productionRefusesToStartWhenRolesRequireTwoFactorWithoutAKey() {
        StaffProperties properties = new StaffProperties();
        properties.setTwoFactorRequiredRoles("admin, management");
        assertThat(properties.requiredRoleSet()).containsExactly("ADMIN", "MANAGEMENT");
        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("prod");
        assertThatThrownBy(() -> new StaffTotpCipher(properties, production)).isInstanceOf(IllegalStateException.class);
        // Dev is allowed (ephemeral key).
        assertThat(new StaffTotpCipher(properties, new MockEnvironment()).available()).isTrue();
    }
}
