package com.harf29.commerce.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressResolverTests {
    private final ClientAddressResolver resolver =
        new ClientAddressResolver(ClientAddressResolver.DEFAULT_TRUSTED_PROXIES);

    private MockHttpServletRequest request(String remote, String forwarded) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        if (forwarded != null) request.addHeader("X-Forwarded-For", forwarded);
        return request;
    }

    @Test
    void ignoresForwardedHeaderFromUntrustedPeer() {
        assertThat(resolver.resolve(request("203.0.113.9", "1.2.3.4"))).isEqualTo("203.0.113.9");
    }

    @Test
    void honorsForwardedHeaderFromPrivatePeer() {
        assertThat(resolver.resolve(request("10.1.2.3", "198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(resolver.resolve(request("127.0.0.1", "198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(resolver.resolve(request("fd12::5", "198.51.100.7"))).isEqualTo("198.51.100.7");
    }

    @Test
    void usesRightMostUntrustedEntryAndIgnoresClientSuppliedPrefix() {
        assertThat(resolver.resolve(request("10.0.0.2", "9.9.9.9, 198.51.100.7, 10.0.0.9")))
            .isEqualTo("198.51.100.7");
    }

    @Test
    void fallsBackToPeerOnGarbageOrMissingHeader() {
        assertThat(resolver.resolve(request("10.0.0.2", "not-an-ip"))).isEqualTo("10.0.0.2");
        assertThat(resolver.resolve(request("10.0.0.2", null))).isEqualTo("10.0.0.2");
    }
}
