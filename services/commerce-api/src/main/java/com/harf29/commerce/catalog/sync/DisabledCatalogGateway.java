package com.harf29.commerce.catalog.sync;

public final class DisabledCatalogGateway implements CatalogGateway {
    private final String source;
    private final String reason;

    public DisabledCatalogGateway(String source, String reason) {
        this.source = source;
        this.reason = reason;
    }

    @Override
    public boolean configured() {
        return false;
    }

    @Override
    public String source() {
        return source;
    }

    @Override
    public CatalogSyncPage fetch(CatalogSyncRequest request) {
        throw new CatalogSyncException(reason);
    }
}
