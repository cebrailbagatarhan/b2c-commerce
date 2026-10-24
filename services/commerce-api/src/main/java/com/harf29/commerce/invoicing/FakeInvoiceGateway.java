package com.harf29.commerce.invoicing;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demo/test invoice provider. NOT a real integration and NOT a legal document: documents live in
 * memory only, numbers are prefixed "DEMO" and the PDF is a tiny placeholder marked
 * "ÖRNEK — GEÇERSİZ BELGE". Startup is refused outside local/preview mode (same guard idea as
 * FakePaymentGateway). Behaviour can be scripted: transient failure, timeout (optionally after the
 * document was stored, i.e. "timeout then already exists"), rejection and "still processing".
 */
public class FakeInvoiceGateway implements InvoiceGateway {
    public static final String ID = "fake";
    public static final String NOT_VALID_NOTICE = "ÖRNEK — GEÇERSİZ BELGE";
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");

    public enum Step { SUCCESS, TRANSIENT_FAILURE, TIMEOUT_NOT_STORED, TIMEOUT_STORED, REJECTION, PROCESSING }

    private record Doc(String providerDocumentId, String number, UUID ettn, boolean processing, String kind, String originalNumber) {}

    private final Map<String, Doc> documents = new ConcurrentHashMap<>();
    private final Queue<Step> script = new ConcurrentLinkedQueue<>();
    private final AtomicInteger issueCalls = new AtomicInteger();
    private final AtomicInteger returnCalls = new AtomicInteger();
    private final AtomicInteger cancelCalls = new AtomicInteger();
    private final AtomicInteger queryCalls = new AtomicInteger();
    private final AtomicInteger fetchCalls = new AtomicInteger();
    private final AtomicInteger queryFailures = new AtomicInteger();
    private final AtomicInteger fetchFailures = new AtomicInteger();
    private final AtomicInteger sequence = new AtomicInteger();
    private volatile InvoicePayload lastPayload;

    public static void assertSafeToRun(boolean previewMode, Collection<String> activeProfiles) {
        if (!previewMode) {
            throw new IllegalStateException(
                "invoicing.provider=fake yalnız yerel/önizleme modunda (account.preview-mode=true) çalışır; "
                    + "üretimde INVOICE_PROVIDER=disabled kalmalıdır."
            );
        }
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "invoicing.provider=fake üretim benzeri profil (" + profile + ") ile çalıştırılamaz."
                );
            }
        }
    }

    @Override public String providerId() { return ID; }

    @Override public boolean enabled() { return true; }

    /** Scripts the outcome of upcoming issue calls, consumed in order; default is SUCCESS. */
    public FakeInvoiceGateway script(Step... steps) {
        script.addAll(List.of(steps));
        return this;
    }

    public FakeInvoiceGateway failNextQueries(int n) {
        queryFailures.set(n);
        return this;
    }

    public FakeInvoiceGateway failNextFetches(int n) {
        fetchFailures.set(n);
        return this;
    }

    public void reset() {
        documents.clear();
        script.clear();
        issueCalls.set(0);
        returnCalls.set(0);
        cancelCalls.set(0);
        queryCalls.set(0);
        fetchCalls.set(0);
        queryFailures.set(0);
        fetchFailures.set(0);
        sequence.set(0);
        lastPayload = null;
    }

    public InvoicePayload lastPayload() { return lastPayload; }
    /** Calls of {@link #issue} (sales documents only). */
    public int issueCalls() { return issueCalls.get(); }
    public int returnCalls() { return returnCalls.get(); }
    public int cancelCalls() { return cancelCalls.get(); }
    public int queryCalls() { return queryCalls.get(); }
    public int fetchCalls() { return fetchCalls.get(); }
    public int documentCount() { return documents.size(); }

    @Override
    public IssueResult issue(InvoicePayload payload, String idempotencyKey) {
        issueCalls.incrementAndGet();
        lastPayload = payload;
        return create(idempotencyKey, "SALE", null);
    }

    /** Scripted outcome (shared with {@link #issue}), then a stored demo document of the given kind. */
    private IssueResult create(String idempotencyKey, String kind, String originalNumber) {
        Step step = script.poll();
        if (step == null) step = Step.SUCCESS;
        switch (step) {
            case TRANSIENT_FAILURE -> throw new InvoiceTransientException("fake_unavailable");
            case TIMEOUT_NOT_STORED -> throw new InvoiceTimeoutException("fake_timeout");
            case TIMEOUT_STORED -> {
                store(idempotencyKey, false, kind, originalNumber);
                throw new InvoiceTimeoutException("fake_timeout");
            }
            case REJECTION -> throw new InvoiceRejectedException("fake_rejected");
            case PROCESSING -> {
                return result(store(idempotencyKey, true, kind, originalNumber));
            }
            default -> { }
        }
        return result(store(idempotencyKey, false, kind, originalNumber));
    }

    @Override
    public Optional<IssueResult> queryByIdempotencyKey(String idempotencyKey) {
        queryCalls.incrementAndGet();
        if (queryFailures.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            throw new InvoiceTransientException("fake_query_unavailable");
        }
        Doc doc = documents.get(idempotencyKey);
        if (doc == null) return Optional.empty();
        if (doc.processing()) {
            // The demo provider finishes processing the first time somebody asks.
            Doc done = new Doc(doc.providerDocumentId(), doc.number(), doc.ettn(), false, doc.kind(), doc.originalNumber());
            documents.put(idempotencyKey, done);
            return Optional.of(result(done));
        }
        return Optional.of(result(doc));
    }

    @Override
    public IssueResult cancel(String originalProviderDocumentId, String reason, String idempotencyKey) {
        cancelCalls.incrementAndGet();
        String originalNumber = original(originalProviderDocumentId);
        return create(idempotencyKey, "CANCEL", originalNumber);
    }

    @Override
    public IssueResult issueReturn(InvoicePayload payload, String originalProviderDocumentId, String idempotencyKey) {
        returnCalls.incrementAndGet();
        lastPayload = payload;
        String originalNumber = original(originalProviderDocumentId);
        return create(idempotencyKey, "RETURN", originalNumber);
    }

    /** A credit document can only refer to a sales document this provider really issued. */
    private String original(String originalProviderDocumentId) {
        return documents.values().stream()
            .filter(d -> d.providerDocumentId().equals(originalProviderDocumentId) && "SALE".equals(d.kind())
                && !d.processing())
            .map(Doc::number).findFirst()
            .orElseThrow(() -> new InvoiceRejectedException("fake_original_not_found"));
    }

    @Override
    public DocumentFile fetchDocument(String providerDocumentId, DocumentFormat format) {
        fetchCalls.incrementAndGet();
        if (fetchFailures.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            throw new InvoiceTransientException("fake_fetch_unavailable");
        }
        Doc doc = documents.values().stream()
            .filter(d -> d.providerDocumentId().equals(providerDocumentId)).findFirst()
            .orElseThrow(() -> new InvoiceRejectedException("fake_not_found"));
        return new DocumentFile(format, format == DocumentFormat.PDF
            ? placeholderPdf(doc.number(), doc.kind(), doc.originalNumber()) : placeholderXml(doc));
    }

    private Doc store(String key, boolean processing, String kind, String originalNumber) {
        return documents.computeIfAbsent(key, k -> {
            int n = sequence.incrementAndGet();
            return new Doc("demo-doc-" + n, String.format("DEMO%09d", n),
                UUID.nameUUIDFromBytes(("demo:" + k).getBytes(StandardCharsets.UTF_8)), processing, kind, originalNumber);
        });
    }

    private static IssueResult result(Doc doc) {
        return new IssueResult(doc.providerDocumentId(), doc.number(), doc.ettn(),
            doc.processing() ? ProviderStatus.PROCESSING : ProviderStatus.ISSUED, null);
    }

    private static byte[] placeholderXml(Doc doc) {
        // Deliberately NOT a UBL/GİB document: a plainly invented marker so it can never pass for one.
        return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<DemoBelge gecerli=\"false\" not=\"" + NOT_VALID_NOTICE
            + "\" tur=\"" + doc.kind() + "\" numara=\"" + doc.number() + "\""
            + (doc.originalNumber() == null ? "" : " referans=\"" + doc.originalNumber() + "\"")
            + "/>\n").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Minimal one-page PDF (Helvetica). Code 128 is remapped to Idotaccent so the headline can show
     * "İ"; the exact notice is also stored as the UTF-16 document title.
     */
    static byte[] placeholderPdf(String number) {
        return placeholderPdf(number, "SALE", null);
    }

    static byte[] placeholderPdf(String number, String kind, String originalNumber) {
        String what = switch (kind) {
            case "RETURN" -> "DEMO credit note (iade faturasi) placeholder - not a legal document";
            case "CANCEL" -> "DEMO cancellation (iptal) placeholder - not a legal document";
            default -> "DEMO invoice placeholder - not a legal document";
        };
        String content = "BT /F1 24 Tf 60 760 Td (\\326RNEK \\227 GE\\307ERS\\200Z BELGE) Tj ET\n"
            + "BT /F1 12 Tf 60 730 Td (" + what + ") Tj ET\n"
            + "BT /F1 12 Tf 60 710 Td (No: " + number + ") Tj ET\n"
            + (originalNumber == null ? "" : "BT /F1 12 Tf 60 690 Td (Ref: " + originalNumber + ") Tj ET\n");
        StringBuilder title = new StringBuilder("FEFF");
        for (byte b : NOT_VALID_NOTICE.getBytes(StandardCharsets.UTF_16BE)) title.append(String.format("%02X", b));
        List<String> objects = new ArrayList<>();
        objects.add("<< /Type /Catalog /Pages 2 0 R >>");
        objects.add("<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        objects.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>");
        objects.add("<< /Length " + content.length() + " >>\nstream\n" + content + "endstream");
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding 6 0 R >>");
        objects.add("<< /Type /Encoding /BaseEncoding /WinAnsiEncoding /Differences [128 /Idotaccent] >>");
        objects.add("<< /Title <" + title + "> /Producer (commerce-api demo) >>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            offsets.add(out.size());
            write(out, (i + 1) + " 0 obj\n" + objects.get(i) + "\nendobj\n");
        }
        int xref = out.size();
        StringBuilder table = new StringBuilder("xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) table.append(String.format("%010d 00000 n \n", offset));
        table.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R /Info 7 0 R >>\nstartxref\n")
            .append(xref).append("\n%%EOF\n");
        write(out, table.toString());
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
    }
}
