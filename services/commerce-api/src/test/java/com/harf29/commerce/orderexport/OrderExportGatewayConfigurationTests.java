package com.harf29.commerce.orderexport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class OrderExportGatewayConfigurationTests {
    @Configuration
    @EnableConfigurationProperties(OrderExportProperties.class)
    static class Support {}

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(Support.class, OrderExportConfiguration.class);
    }

    @Test
    void defaultIsDisabledAndNeverFakesSuccess() {
        runner().run(context -> {
            OrderExportGateway gateway = context.getBean(OrderExportGateway.class);
            assertThat(gateway).isInstanceOf(DisabledOrderExportGateway.class);
            assertThat(gateway.enabled()).isFalse();
            assertThatThrownBy(() -> gateway.export(null))
                .hasMessage("ERP bağlantısı yapılandırılmadı");
            assertThatThrownBy(() -> gateway.findByExternalKey("b2c:x"))
                .hasMessage("ERP bağlantısı yapılandırılmadı");
        });
    }

    @Test
    void fakeProviderNeedsPreviewModeAndNoProductionProfile() {
        runner().withPropertyValues("order-export.provider=fake")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("order-export.provider=fake", "account.preview-mode=true", "spring.profiles.active=prod")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("order-export.provider=fake", "account.preview-mode=true")
            .run(context -> assertThat(context.getBean(OrderExportGateway.class))
                .isInstanceOf(FakeOrderExportGateway.class));
    }

    @Test
    void unknownProviderFailsStartup() {
        runner().withPropertyValues("order-export.provider=netsis")
            .run(context -> assertThat(context).hasFailed());
    }
}
