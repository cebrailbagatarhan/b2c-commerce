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

    private static StaffTotpCipher rotated(String current, String previous) {
        StaffProperties properties = new StaffProperties();
        properties.setTotpEncryptionKey(current);
        properties.setTotpEncryptionKeyPrevious(previous);
        return new StaffTotpCipher(properties, new MockEnvironment());
    }

    @Test
    void previousKeysDecryptOldDataButNewDataUsesTheCurrentKeyOnly() {
        StaffTotpCipher old = cipher(KEY_A);
        byte[] secret = Totp.newSecret();
        byte[] stored = old.encrypt(7, secret);
        String oldFingerprint = old.fingerprint();

        StaffTotpCipher next = rotated(KEY_B, KEY_A);
        assertThat(next.isCurrent(oldFingerprint)).isFalse();
        assertThat(next.canRead(oldFingerprint)).isTrue();
        assertThat(next.previousKeyCount()).isEqualTo(1);
        assertThat(next.decrypt(7, stored, oldFingerprint)).isEqualTo(secret);
        // Round trip with the new key; the old key can no longer read it, so nothing is written with it.
        byte[] fresh = next.encrypt(7, secret);
        assertThat(next.decrypt(7, fresh, next.fingerprint())).isEqualTo(secret);
        assertThatThrownBy(() -> old.decrypt(7, fresh)).isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        assertThat(next.fingerprint()).isEqualTo(cipher(KEY_B).fingerprint());
    }

    @Test
    void unknownOrWrongKeysFailClosed() {
        StaffTotpCipher old = cipher(KEY_A);
        byte[] stored = old.encrypt(7, Totp.newSecret());
        String oldFingerprint = old.fingerprint();
        // The old key was dropped from the list: its fingerprint matches nothing.
        StaffTotpCipher dropped = cipher(KEY_B);
        assertThat(dropped.canRead(oldFingerprint)).isFalse();
        assertThatThrownBy(() -> dropped.decrypt(7, stored, oldFingerprint))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        // A row that claims the current key's fingerprint cannot be opened when it was written with another key.
        StaffTotpCipher next = rotated(KEY_B, KEY_A);
        assertThatThrownBy(() -> next.decrypt(7, stored, next.fingerprint()))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        assertThatThrownBy(() -> next.decrypt(7, stored, "0000000000000000"))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        // Still bound to the account and tamper-evident under a previous key.
        assertThatThrownBy(() -> next.decrypt(8, stored, oldFingerprint))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
        byte[] tampered = stored.clone();
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(() -> next.decrypt(7, tampered, oldFingerprint))
            .isInstanceOf(StaffTotpCipher.TwoFactorUnavailableException.class);
    }

    @Test
    void recoveryHashCandidatesCoverCurrentThenPreviousKeys() {
        StaffTotpCipher next = rotated(KEY_B, KEY_A + ", " + KEY_A);
        assertThat(next.previousKeyCount()).isEqualTo(1); // duplicates collapse
        assertThat(next.recoveryCodeHashCandidates("ABCDE23456")).containsExactly(
            cipher(KEY_B).hashRecoveryCode("ABCDE23456"), cipher(KEY_A).hashRecoveryCode("ABCDE23456"));
        // A previous key equal to the current one is ignored.
        assertThat(rotated(KEY_A, KEY_A).previousKeyCount()).isZero();
    }

    @Test
    void previousKeysNeedACurrentKeyAndMustBeValid() {
        assertThatThrownBy(() -> rotated("", KEY_A)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rotated(KEY_B, "bad key !!")).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("PREVIOUS");
        assertThatThrownBy(() -> rotated(KEY_B, Base64.getEncoder().encodeToString(new byte[8])))
            .isInstanceOf(IllegalStateException.class);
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
