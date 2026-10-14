package com.harf29.commerce.invoicing;

import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class InvoiceGatewayConfiguration {
    @Bean
    InvoiceGateway invoiceGateway(
        InvoiceProperties properties,
        Environment environment,
        @Value("${account.preview-mode:false}") boolean previewMode
    ) {
        String provider = properties.getProvider() == null
            ? DisabledInvoiceGateway.ID
            : properties.getProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "", DisabledInvoiceGateway.ID -> new DisabledInvoiceGateway();
            case FakeInvoiceGateway.ID -> {
                FakeInvoiceGateway.assertSafeToRun(previewMode, Arrays.asList(environment.getActiveProfiles()));
                yield new FakeInvoiceGateway();
            }
            default -> throw new IllegalStateException(
                "Bilinmeyen invoicing.provider değeri: " + provider + " (disabled|fake)"
            );
        };
    }
}
