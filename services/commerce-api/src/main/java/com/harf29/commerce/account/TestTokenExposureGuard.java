package com.harf29.commerce.account;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * {@code account.expose-test-tokens=true} echoes verification, password-reset, e-mail-change and undo
 * tokens in API responses so end-to-end tests can skip the mailbox. In production that lets anyone reset
 * any account's password, so the application refuses to start with it under a production-like profile
 * (same idea as the fake payment/carrier gateways and the dev mailbox).
 */
@Component
public class TestTokenExposureGuard {
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");

    public TestTokenExposureGuard(AccountProperties properties, Environment environment) {
        assertSafe(properties.isExposeTestTokens(), java.util.Arrays.asList(environment.getActiveProfiles()));
    }

    static void assertSafe(boolean exposeTestTokens, Collection<String> activeProfiles) {
        if (!exposeTestTokens) return;
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "account.expose-test-tokens (ACCOUNT_EXPOSE_TEST_TOKENS) üretim benzeri profil (" + profile
                        + ") ile çalıştırılamaz; doğrulama ve parola sıfırlama bağlantıları yalnız e-postayla gider."
                );
            }
        }
    }
}
