package com.harf29.commerce.catalog.cache;

import java.io.Serializable;
import java.util.Optional;

public interface PublicCatalogCache {
    <T extends Serializable> Optional<T> get(String key, Class<T> type);

    void put(String key, Serializable value);

    void invalidateAll();
}
