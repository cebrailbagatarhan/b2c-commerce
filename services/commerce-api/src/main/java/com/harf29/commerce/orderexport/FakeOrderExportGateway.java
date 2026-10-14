package com.harf29.commerce.orderexport;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demo/test ERP. NOT a real integration: documents live in memory only. Startup is refused
 * outside local/preview mode (same guard idea as FakePaymentGateway). Behaviour can be scripted:
 * transient failure, timeout (optionally after the document was stored, i.e. "timeout then
 * already exists"), permanent rejection and a failing status query.
 */
public class FakeOrderExportGateway implements OrderExportGateway {
    public static final String ID = "fake";
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");

    public enum Step { SUCCESS, TRANSIENT_FAILURE, TIMEOUT_NOT_STORED, TIMEOUT_STORED, PERMANENT_REJECTION }

    private final Map<String, String> documents = new ConcurrentHashMap<>();
    private final Queue<Step> script = new ConcurrentLinkedQueue<>();
    private final AtomicInteger exportCalls = new AtomicInteger();
    private final AtomicInteger queryCalls = new AtomicInteger();
    private final AtomicInteger queryFailures = new AtomicInteger();
    private volatile OrderExportPayload lastPayload;

    public static void assertSafeToRun(boolean previewMode, Collection<String> activeProfiles) {
        if (!previewMode) {
            throw new IllegalStateException(
                "order-export.provider=fake yalnız yerel/önizleme modunda (account.preview-mode=true) çalışır; "
                    + "üretimde ORDER_EXPORT_PROVIDER=disabled kalmalıdır."
            );
        }
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "order-export.provider=fake üretim benzeri profil (" + profile + ") ile çalıştırılamaz."
                );
            }
        }
    }

    @Override
    public String providerId() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    /** Scripts the outcome of upcoming export calls, consumed in order; default is SUCCESS. */
    public FakeOrderExportGateway script(Step... steps) {
        script.addAll(List.of(steps));
        return this;
    }

    /** The next n status queries fail (ERP unreachable while recovering from a timeout). */
    public FakeOrderExportGateway failNextQueries(int n) {
        queryFailures.set(n);
        return this;
    }

    public void reset() {
        documents.clear();
        script.clear();
        exportCalls.set(0);
        queryCalls.set(0);
        queryFailures.set(0);
        lastPayload = null;
    }

    public OrderExportPayload lastPayload() { return lastPayload; }
    public int exportCalls() { return exportCalls.get(); }
    public int queryCalls() { return queryCalls.get(); }
    public int documentCount() { return documents.size(); }
    public Optional<String> documentFor(String externalKey) { return Optional.ofNullable(documents.get(externalKey)); }

    @Override
    public ExportReceipt export(OrderExportPayload payload) {
        exportCalls.incrementAndGet();
        lastPayload = payload;
        Step step = script.poll();
        if (step == null) step = Step.SUCCESS;
        switch (step) {
            case TRANSIENT_FAILURE -> throw new TransientExportException("Sahte ERP geçici olarak kullanılamıyor.");
            case TIMEOUT_NOT_STORED -> throw new ExportTimeoutException("Sahte ERP zaman aşımı.");
            case TIMEOUT_STORED -> {
                store(payload.externalKey());
                throw new ExportTimeoutException("Sahte ERP zaman aşımı (belge oluşmuş olabilir).");
            }
            case PERMANENT_REJECTION -> throw new PermanentExportException("Sahte ERP siparişi reddetti.");
            default -> { }
        }
        return new ExportReceipt(store(payload.externalKey()));
    }

    @Override
    public Optional<ExportReceipt> findByExternalKey(String externalKey) {
        queryCalls.incrementAndGet();
        if (queryFailures.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            throw new TransientExportException("Sahte ERP durum sorgusu başarısız.");
        }
        return Optional.ofNullable(documents.get(externalKey)).map(ExportReceipt::new);
    }

    private String store(String externalKey) {
        return documents.computeIfAbsent(externalKey, key -> "FAKE-DOC-" + key);
    }
}
