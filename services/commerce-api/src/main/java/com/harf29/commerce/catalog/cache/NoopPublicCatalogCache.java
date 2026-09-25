package com.harf29.commerce.catalog.cache;

import java.io.Serializable;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "catalog.cache", name = "enabled", havingValue = "false", matchIfMissing = true)
public class NoopPublicCatalogCache implements PublicCatalogCache {
    @Override
    public <T extends Serializable> Optional<T> get(String key, Class<T> type) {
        return Optional.empty();
    }

    @Override
    public void put(String key, Serializable value) {
        // Cache intentionally disabled.
    }

    @Override
    public void invalidateAll() {
        // Cache intentionally disabled.
    }
}
