package com.harf29.commerce.catalog.sync;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

final class FakeCatalogGateway implements CatalogGateway {
    private static final String ROOT = "<root>";

    private final String source;
    private final Map<String, CatalogSyncPage> pages = new ConcurrentHashMap<>();
    private final Set<String> failingCursors = ConcurrentHashMap.newKeySet();
    private final AtomicReference<CatalogSyncRequest> lastRequest = new AtomicReference<>();
    private volatile boolean configured = true;

    FakeCatalogGateway(String source) {
        this.source = source;
    }

    static FakeCatalogGateway single(String source, List<CatalogProductSnapshot> products, String watermark) {
        FakeCatalogGateway gateway = new FakeCatalogGateway(source);
        gateway.setSinglePage(products, watermark);
        return gateway;
    }

    void setSinglePage(List<CatalogProductSnapshot> products, String watermark) {
        pages.clear();
        pages.put(ROOT, CatalogSyncPage.complete(products, watermark));
        failingCursors.clear();
    }

    void setPage(String cursor, CatalogSyncPage page) {
        pages.put(key(cursor), page);
    }

    void clearPages() {
        pages.clear();
        failingCursors.clear();
    }

    void failOnCursor(String cursor) {
        failingCursors.add(key(cursor));
    }

    void clearFailures() {
        failingCursors.clear();
    }

    CatalogSyncRequest lastRequest() {
        return lastRequest.get();
    }

    void configured(boolean configured) {
        this.configured = configured;
    }

    @Override
    public boolean configured() {
        return configured;
    }

    @Override
    public String source() {
        return source;
    }

    @Override
    public CatalogSyncPage fetch(CatalogSyncRequest request) {
        lastRequest.set(request);
        String key = key(request.cursor());
        if (failingCursors.contains(key)) {
            throw new CatalogSyncException("Fake gateway failure at cursor " + request.cursor());
        }
        CatalogSyncPage page = pages.get(key);
        if (page == null) {
            throw new CatalogSyncException("No fake page for cursor " + request.cursor());
        }
        return page;
    }

    private static String key(String cursor) {
        return cursor == null ? ROOT : cursor;
    }
}
