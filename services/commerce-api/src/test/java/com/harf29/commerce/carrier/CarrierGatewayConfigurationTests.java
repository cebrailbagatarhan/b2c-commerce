package com.harf29.commerce.carrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class CarrierGatewayConfigurationTests {
    @Configuration
    @EnableConfigurationProperties(CarrierProperties.class)
    static class Support {
        @Bean ObjectMapper objectMapper() { return JsonMapper.builder().build(); }
    }

    private static final String[] SENDER = {
        "carrier.sender.company-name=Test Gonderici", "carrier.sender.address-line=Test Mah. 1",
        "carrier.sender.city=Test Sehir", "carrier.sender.phone=0000000000",
        "carrier.fake.webhook-secret=test-only-carrier-secret-0123456789abcdef"
    };

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(Support.class, CarrierConfiguration.class);
    }

    @Test
    void defaultIsDisabledAndNeverFakesSuccess() {
        runner().run(context -> {
            CarrierGateway gateway = context.getBean(CarrierGateway.class);
            assertThat(gateway).isInstanceOf(DisabledCarrierGateway.class);
            assertThat(gateway.enabled()).isFalse();
            assertThatThrownBy(() -> gateway.createShipment(null)).hasMessage("Kargo entegrasyonu yapılandırılmadı");
            assertThatThrownBy(() -> gateway.queryShipment("k", null)).hasMessage("Kargo entegrasyonu yapılandırılmadı");
        });
    }

    @Test
    void fakeProviderNeedsPreviewModeNoProductionProfileSecretAndSender() {
        runner().withPropertyValues(concat("carrier.provider=fake", SENDER))
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues(concat("carrier.provider=fake", concat("account.preview-mode=true", concat("spring.profiles.active=prod", SENDER))))
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("carrier.provider=fake", "account.preview-mode=true")
            .run(context -> assertThat(context).hasFailed());
        // secret ok but sender profile missing
        runner().withPropertyValues("carrier.provider=fake", "account.preview-mode=true",
                "carrier.fake.webhook-secret=test-only-carrier-secret-0123456789abcdef")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues(concat("carrier.provider=fake", concat("account.preview-mode=true", SENDER)))
            .run(context -> assertThat(context.getBean(CarrierGateway.class)).isInstanceOf(FakeCarrierGateway.class));
    }

    @Test
    void unknownProviderFailsStartup() {
        runner().withPropertyValues("carrier.provider=somecarrier")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void fakeLabelIsAnObviousPlaceholderAndTrackingNumbersAreDemoPrefixed() {
        byte[] pdf = FakeCarrierGateway.placeholderLabel("DEMO123");
        String text = new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertThat(text).startsWith("%PDF-1.4").contains("GECERSIZ ETIKET").contains("DEMO").endsWith("%%EOF\n");
        // the Turkish headline is present (Differences-encoded octal escapes)
        assertThat(text).contains("\\200RNEK \\203 GE\\201ERS\\202Z");
    }

    private static String[] concat(String first, String... rest) {
        String[] out = new String[rest.length + 1];
        out[0] = first;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }
}
