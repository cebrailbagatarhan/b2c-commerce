package com.harf29.commerce.testsupport;

import java.util.List;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Gives every Spring test context its own freshly cloned, migrated database on the shared PostgreSQL server
 * (see {@link SharedPostgres}); registered in {@code META-INF/spring.factories}. The customizer has no state, so it
 * does not split context-cache keys: classes with identical configuration still share one cached context.
 */
public class SharedPostgresContextCustomizerFactory implements ContextCustomizerFactory {
    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return new Customizer();
    }

    private record Customizer() implements ContextCustomizer {
        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            SharedPostgres.Server server = SharedPostgres.newMigratedDatabase();
            TestPropertyValues.of(
                "spring.datasource.url=" + server.jdbcUrl(),
                "spring.datasource.username=" + server.username(),
                "spring.datasource.password=" + server.password()).applyTo(context);
        }
    }
}
