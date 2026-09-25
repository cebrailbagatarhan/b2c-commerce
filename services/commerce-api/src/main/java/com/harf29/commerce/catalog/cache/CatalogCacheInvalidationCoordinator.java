package com.harf29.commerce.catalog.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class CatalogCacheInvalidationCoordinator {
    private final PublicCatalogCache cache;

    public CatalogCacheInvalidationCoordinator(PublicCatalogCache cache) {
        this.cache = cache;
    }

    public void invalidateAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cache.invalidateAll();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cache.invalidateAll();
            }
        });
    }
}
