package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserAgentSummaryTests {
    @Test
    void reducesUserAgentsToBrowserAndOsFamily() {
        assertThat(UserAgentSummary.of(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0"))
            .isEqualTo("Edge · Windows");
        assertThat(UserAgentSummary.of(
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"))
            .isEqualTo("Safari · iOS");
        assertThat(UserAgentSummary.of("Mozilla/5.0 (X11; Linux x86_64; rv:131.0) Gecko/20100101 Firefox/131.0"))
            .isEqualTo("Firefox · Linux");
        assertThat(UserAgentSummary.of(null)).isEqualTo("Bilinmeyen cihaz");
        assertThat(UserAgentSummary.of("curl/8.0")).doesNotContain("8.0");
    }
}
