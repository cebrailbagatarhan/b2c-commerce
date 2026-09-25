package com.harf29.commerce.catalog.sync;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CatalogGatewayConfiguration {
    @Bean
    @ConditionalOnProperty(prefix = "netsis", name = "driver", havingValue = "disabled", matchIfMissing = true)
    CatalogGateway disabledCatalogGateway() {
        return new DisabledCatalogGateway(
            "netsis",
            "Netsis catalog gateway is disabled. Configure and verify the real adapter in N06."
        );
    }
}
