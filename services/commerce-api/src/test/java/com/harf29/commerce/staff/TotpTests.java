package com.harf29.commerce.staff;

import com.harf29.commerce.brand.BrandProperties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TotpTests {
    private static final byte[] SHA1_SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SHA256_SECRET = "12345678901234567890123456789012".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SHA512_SECRET =
        "1234567890123456789012345678901234567890123456789012345678901234".getBytes(StandardCharsets.US_ASCII);

    /** RFC 6238 appendix B: 8-digit codes for T = floor(time / 30). */
    @Test
    void matchesTheRfc6238TestVectors() {
        long[] times = {59L, 1111111109L, 1111111111L, 1234567890L, 2000000000L, 20000000000L};
        String[] sha1 = {"94287082", "07081804", "14050471", "89005924", "69279037", "65353130"};
        String[] sha256 = {"46119246", "68084774", "67062674", "91819424", "90698825", "77737706"};
        String[] sha512 = {"90693936", "25091201", "99943326", "93441116", "38618901", "47863826"};
        for (int i = 0; i < times.length; i++) {
            long step = times[i] / 30;
            assertThat(Totp.code(SHA1_SECRET, step, 8, "HmacSHA1")).as("sha1 @" + times[i]).isEqualTo(sha1[i]);
            assertThat(Totp.code(SHA256_SECRET, step, 8, "HmacSHA256")).as("sha256 @" + times[i]).isEqualTo(sha256[i]);
            assertThat(Totp.code(SHA512_SECRET, step, 8, "HmacSHA512")).as("sha512 @" + times[i]).isEqualTo(sha512[i]);
        }
    }

    /** RFC 4226 appendix D HOTP values (counter 0..9, 6 digits). */
    @Test
    void matchesTheRfc4226HotpValues() {
        String[] expected = {"755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489"};
        for (int counter = 0; counter < expected.length; counter++) {
            assertThat(Totp.code(SHA1_SECRET, counter)).isEqualTo(expected[counter]);
        }
    }

    @Test
    void keepsLeadingZeros() {
        // RFC 6238 vector 07081804 has a leading zero at 8 digits; 6 digits must also be zero padded.
        assertThat(Totp.code(SHA1_SECRET, 1111111109L / 30)).hasSize(6).isEqualTo("081804");
    }

    @Test
    void acceptsPlusMinusOneStepButNotTwo() {
        long now = 1_700_000_000L / 30;
        String current = Totp.code(SHA1_SECRET, now);
        assertThat(Totp.matchingStep(SHA1_SECRET, current, now, 1)).isEqualTo(now);
        assertThat(Totp.matchingStep(SHA1_SECRET, Totp.code(SHA1_SECRET, now - 1), now, 1)).isEqualTo(now - 1);
        assertThat(Totp.matchingStep(SHA1_SECRET, Totp.code(SHA1_SECRET, now + 1), now, 1)).isEqualTo(now + 1);
        assertThat(Totp.matchingStep(SHA1_SECRET, Totp.code(SHA1_SECRET, now - 2), now, 1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SHA1_SECRET, Totp.code(SHA1_SECRET, now + 2), now, 1)).isEqualTo(-1);
    }

    @Test
    void rejectsMalformedInput() {
        long now = 1_700_000_000L / 30;
        assertThat(Totp.matchingStep(SHA1_SECRET, null, now, 1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SHA1_SECRET, "12345", now, 1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SHA1_SECRET, "1234567", now, 1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SHA1_SECRET, "12a456", now, 1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SHA1_SECRET, "      ", now, 1)).isEqualTo(-1);
    }

    @Test
    void base32FollowsRfc4648() {
        // RFC 4648 section 10 vectors, unpadded.
        assertThat(Totp.base32("".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(Totp.base32("f".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MY");
        assertThat(Totp.base32("fo".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXQ");
        assertThat(Totp.base32("foo".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6");
        assertThat(Totp.base32("foob".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YQ");
        assertThat(Totp.base32("fooba".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTB");
        assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(Totp.base32(SHA1_SECRET)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(new String(Totp.fromBase32("mzxw 6ytb-oi=="), StandardCharsets.US_ASCII)).isEqualTo("foobar");
        assertThatThrownBy(() -> Totp.fromBase32("MZXW1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void base32RoundTripsRandomSecrets() {
        for (int i = 0; i < 50; i++) {
            byte[] secret = Totp.newSecret();
            assertThat(secret).hasSize(Totp.SECRET_BYTES);
            assertThat(Totp.fromBase32(Totp.base32(secret))).isEqualTo(secret);
        }
    }

    @Test
    void otpauthUriIsEscapedAndComplete() {
        String uri = Totp.otpauthUri(BrandProperties.DEFAULT_BRAND_NAME, "ayse+test@example.test", SHA1_SECRET);
        assertThat(uri).startsWith("otpauth://totp/%C3%96rnek%20Ma%C4%9Faza:ayse%2Btest%40example.test?");
        assertThat(uri).contains("secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ")
            .contains("issuer=%C3%96rnek%20Ma%C4%9Faza")
            .contains("algorithm=SHA1").contains("digits=6").contains("period=30");
    }
}
