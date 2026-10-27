package com.harf29.commerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class PaymentGatewayConfigurationTests {
    private static final String SECRET = "unit-test-only-secret-0123456789abcdefghij";

    @Configuration
    @EnableConfigurationProperties(PaymentProperties.class)
    static class Support {
        @Bean
        ObjectMapper objectMapper() {
            return JsonMapper.builder().build();
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
            .withUserConfiguration(Support.class, PaymentGatewayConfiguration.class);
    }

    @Test
    void defaultIsDisabledAndNeverFakesSuccess() {
        runner().run(context -> {
            PaymentGateway gateway = context.getBean(PaymentGateway.class);
            assertThat(gateway).isInstanceOf(DisabledPaymentGateway.class);
            assertThat(gateway.enabled()).isFalse();
            assertThatThrownBy(() -> gateway.createSession(
                new PaymentGateway.SessionRequest("a", "o", java.math.BigDecimal.TEN, "TRY", "/x")
            )).isInstanceOf(PaymentException.class).hasMessage("Gerçek ödeme henüz kapalı.");
            assertThatThrownBy(() -> gateway.queryStatus("x")).isInstanceOf(PaymentException.class);
        });
    }

    @Test
    void fakeProviderRefusesToStartOutsidePreviewMode() {
        runner()
            .withPropertyValues("payment.provider=fake", "payment.fake.webhook-secret=" + SECRET)
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void fakeProviderRefusesToStartWithProductionProfileOrWeakSecret() {
        runner()
            .withPropertyValues(
                "payment.provider=fake", "payment.fake.webhook-secret=" + SECRET,
                "account.preview-mode=true", "spring.profiles.active=prod"
            )
            .run(context -> assertThat(context).hasFailed());
        runner()
            .withPropertyValues("payment.provider=fake", "payment.fake.webhook-secret=short", "account.preview-mode=true")
            .run(context -> assertThat(context).hasFailed());
        assertThatThrownBy(() -> FakePaymentGateway.assertSafeToRun(true, List.of("Production"), SECRET))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void fakeProviderStartsInPreviewModeAndUnknownProviderFails() {
        runner()
            .withPropertyValues("payment.provider=fake", "payment.fake.webhook-secret=" + SECRET, "account.preview-mode=true")
            .run(context -> assertThat(context.getBean(PaymentGateway.class)).isInstanceOf(FakePaymentGateway.class));
        runner().withPropertyValues("payment.provider=iyzico-ish")
            .run(context -> assertThat(context).hasFailed());
    }
}
