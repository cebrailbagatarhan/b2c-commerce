package com.harf29.commerce.salesfeed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Default configuration: the feature flag is off, so the feed does not exist. */
@SpringBootTest
@AutoConfigureMockMvc
class GoogleMerchantFeedDisabledIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired GoogleMerchantFeedService service;

    @Test
    void feedIsNotFoundWhenDisabledByDefault() throws Exception {
        assertThat(mvc.perform(get(GoogleMerchantFeedIntegrationTests.PATH)).andReturn().getResponse().getStatus()).isEqualTo(404);
        var status = service.status();
        assertThat(status.enabled()).isFalse();
        assertThat(status.active()).isFalse();
        assertThat(status.itemCount()).isZero();
    }

    @Test
    void enabledWithoutValidBaseUrlStaysDisabled() {
        FeedProperties properties = new FeedProperties();
        properties.setGoogleMerchantEnabled(true);
        assertThat(properties.isGoogleMerchantActive()).isFalse();
        properties.setPublicBaseUrl("ftp://magaza.example");
        assertThat(properties.isGoogleMerchantActive()).isFalse();
        properties.setPublicBaseUrl("not a url");
        assertThat(properties.isGoogleMerchantActive()).isFalse();
        properties.setPublicBaseUrl("https://user:pw@magaza.example");
        assertThat(properties.isGoogleMerchantActive()).isFalse();
        properties.setPublicBaseUrl("https://magaza.example/path/");
        assertThat(properties.isGoogleMerchantActive()).isTrue();
        assertThat(properties.resolvedBaseUrl()).isEqualTo("https://magaza.example");
    }
}
