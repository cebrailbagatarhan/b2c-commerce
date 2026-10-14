package com.harf29.commerce.orderexport;

import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class OrderExportConfiguration {
    @Bean
    OrderExportGateway orderExportGateway(
        OrderExportProperties properties,
        Environment environment,
        @Value("${account.preview-mode:false}") boolean previewMode
    ) {
        String provider = properties.getProvider() == null
            ? DisabledOrderExportGateway.ID
            : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "", DisabledOrderExportGateway.ID -> new DisabledOrderExportGateway();
            case FakeOrderExportGateway.ID -> {
                FakeOrderExportGateway.assertSafeToRun(previewMode, Arrays.asList(environment.getActiveProfiles()));
                yield new FakeOrderExportGateway();
            }
            default -> throw new IllegalStateException(
                "Bilinmeyen order-export.provider değeri: " + provider + " (disabled|fake)"
            );
        };
    }
}
