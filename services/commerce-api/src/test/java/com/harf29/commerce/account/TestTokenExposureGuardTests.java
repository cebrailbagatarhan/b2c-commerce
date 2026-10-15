package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class TestTokenExposureGuardTests {
    @Test
    void exposingTokensIsRefusedUnderProductionLikeProfiles() {
        for (String profile : new String[] {"prod", "production", "live", "Production", " PROD "}) {
            assertThatThrownBy(() -> TestTokenExposureGuard.assertSafe(true, List.of("metrics", profile)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expose-test-tokens");
        }
    }

    @Test
    void constructorEnforcesTheGuardFromTheEnvironment() {
        AccountProperties properties = new AccountProperties();
        properties.setExposeTestTokens(true);
        MockEnvironment production = new MockEnvironment();
        production.setActiveProfiles("production");
        assertThatThrownBy(() -> new TestTokenExposureGuard(properties, production))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void localTestsAndDisabledFlagAreUnaffected() {
        assertThatCode(() -> TestTokenExposureGuard.assertSafe(true, List.of())).doesNotThrowAnyException();
        assertThatCode(() -> TestTokenExposureGuard.assertSafe(true, List.of("test", "local"))).doesNotThrowAnyException();
        assertThatCode(() -> TestTokenExposureGuard.assertSafe(false, List.of("production"))).doesNotThrowAnyException();
    }
}
