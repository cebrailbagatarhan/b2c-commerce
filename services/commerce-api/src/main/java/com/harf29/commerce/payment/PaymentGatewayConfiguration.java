package com.harf29.commerce.payment;

import java.time.Clock;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class PaymentGatewayConfiguration {
    @Bean
    PaymentGateway paymentGateway(
        PaymentProperties properties,
        Environment environment,
        ObjectMapper json,
        @Value("${account.preview-mode:false}") boolean previewMode
    ) {
        String provider = properties.getProvider() == null
            ? DisabledPaymentGateway.ID
            : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "", DisabledPaymentGateway.ID -> new DisabledPaymentGateway();
            case FakePaymentGateway.ID -> {
                FakePaymentGateway.assertSafeToRun(
                    previewMode,
                    Arrays.asList(environment.getActiveProfiles()),
                    properties.getFake().getWebhookSecret()
                );
                yield new FakePaymentGateway(
                    properties.getFake().getWebhookSecret(),
                    properties.getFake().getMaxSkewSeconds(),
                    Clock.systemUTC(),
                    json
                );
            }
            default -> throw new IllegalStateException(
                "Bilinmeyen payment.provider değeri: " + provider + " (disabled|fake)"
            );
        };
    }
}
