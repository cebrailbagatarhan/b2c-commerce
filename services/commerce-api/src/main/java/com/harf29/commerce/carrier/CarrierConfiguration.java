package com.harf29.commerce.carrier;

import java.time.Clock;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class CarrierConfiguration {
    @Bean
    CarrierGateway carrierGateway(
        CarrierProperties properties,
        Environment environment,
        ObjectMapper json,
        @Value("${account.preview-mode:false}") boolean previewMode
    ) {
        String provider = properties.getProvider() == null
            ? DisabledCarrierGateway.ID
            : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "", DisabledCarrierGateway.ID -> new DisabledCarrierGateway();
            case FakeCarrierGateway.ID -> {
                FakeCarrierGateway.assertSafeToRun(
                    previewMode,
                    Arrays.asList(environment.getActiveProfiles()),
                    properties.getFake().getWebhookSecret()
                );
                requireSender(properties);
                yield new FakeCarrierGateway(
                    properties.getFake().getWebhookSecret(),
                    properties.getFake().getMaxSkewSeconds(),
                    Clock.systemUTC(),
                    json
                );
            }
            default -> throw new IllegalStateException(
                "Bilinmeyen carrier.provider değeri: " + provider + " (disabled|fake)"
            );
        };
    }

    private static void requireSender(CarrierProperties properties) {
        if (!properties.getSender().complete()) {
            throw new IllegalStateException(
                "Kargo etkinken gönderici profili zorunludur: CARRIER_SENDER_COMPANY_NAME, "
                    + "CARRIER_SENDER_ADDRESS_LINE, CARRIER_SENDER_CITY ve CARRIER_SENDER_PHONE doldurulmalıdır."
            );
        }
    }
}
