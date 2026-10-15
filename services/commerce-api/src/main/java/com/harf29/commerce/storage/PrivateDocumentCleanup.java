package com.harf29.commerce.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Deletes a stored object once the transaction that removed its referencing row has committed (immediately when no
 * transaction is active). Idempotent; a failure is only logged - the orphan sweeper picks the object up later.
 */
public final class PrivateDocumentCleanup {
    private static final Logger log = LoggerFactory.getLogger(PrivateDocumentCleanup.class);

    private PrivateDocumentCleanup() {}

    public static void deleteAfterCommit(PrivateDocumentStores stores, String backend, String key) {
        if (backend == null || key == null || DatabasePrivateDocumentStore.BACKEND.equals(backend)) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { deleteNow(stores, backend, key); }
            });
        } else {
            deleteNow(stores, backend, key);
        }
    }

    static void deleteNow(PrivateDocumentStores stores, String backend, String key) {
        try {
            stores.forBackend(backend).delete(key);
        } catch (RuntimeException e) {
            log.warn("Özel belge nesnesi silinemedi; sahipsiz nesne taraması yeniden deneyecek ({}).", e.getClass().getSimpleName());
        }
    }
}
