package com.harf29.commerce.payment;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Demo provider ("demo sağlayıcı"). It is NOT a real payment provider: no money moves.
 * Its signature scheme is an invention of this repository (HMAC-SHA256 over
 * "{timestamp}.{body}") so that the webhook path is exercised realistically in local and
 * preview environments. Startup is refused outside local/preview mode.
 */
public class FakePaymentGateway implements PaymentGateway {
    public static final String ID = "fake";
    public static final String SIGNATURE_HEADER = "x-fake-signature";
    private static final int MIN_SECRET_LENGTH = 32;
    private static final java.util.Set<String> PRODUCTION_PROFILES =
        java.util.Set.of("prod", "production", "live");

    private final byte[] secret;
    private final long maxSkewSeconds;
    private final Clock clock;
    private final ObjectMapper json;
    private final Map<String, FakeSession> sessions = new ConcurrentHashMap<>();

    public FakePaymentGateway(String webhookSecret, int maxSkewSeconds, Clock clock, ObjectMapper json) {
        this.secret = webhookSecret.getBytes(StandardCharsets.UTF_8);
        this.maxSkewSeconds = Math.max(1, maxSkewSeconds);
        this.clock = clock;
        this.json = json;
    }

    /** Throws when the demo provider must not run in this environment. */
    public static void assertSafeToRun(
        boolean previewMode,
        Collection<String> activeProfiles,
        String webhookSecret
    ) {
        if (!previewMode) {
            throw new IllegalStateException(
                "payment.provider=fake yalnız yerel/önizleme modunda (account.preview-mode=true) çalışır; "
                    + "üretimde PAYMENT_PROVIDER=disabled kalmalıdır."
            );
        }
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "payment.provider=fake üretim benzeri profil (" + profile + ") ile çalıştırılamaz."
                );
            }
        }
        if (webhookSecret == null || webhookSecret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                "payment.fake.webhook-secret en az " + MIN_SECRET_LENGTH + " karakter olmalıdır."
            );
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

    @Override
    public PaymentSession createSession(SessionRequest request) {
        String reference = "fakesess_" + request.attemptKey();
        sessions.putIfAbsent(reference, new FakeSession(
            request.orderKey(), request.attemptKey(), request.amount(), request.currency(), ProviderStatus.PENDING
        ));
        String redirect = "/odeme/demo?siparis=" + enc(request.orderKey()) + "&deneme=" + enc(request.attemptKey());
        return new PaymentSession(reference, redirect);
    }

    @Override
    public NormalizedPaymentEvent verifyAndParse(byte[] rawBody, Map<String, String> headers) {
        String header = headers.get(SIGNATURE_HEADER);
        if (header == null || !signatureValid(rawBody, header)) {
            throw new PaymentException(HttpStatus.UNAUTHORIZED, "Webhook imzası doğrulanamadı.");
        }
        try {
            JsonNode node = json.readTree(rawBody);
            String eventId = required(node, "eventId");
            String paymentReference = required(node, "paymentReference");
            String orderKey = required(node, "orderKey");
            String attemptKey = required(node, "attemptKey");
            String currency = required(node, "currency").toUpperCase(Locale.ROOT);
            BigDecimal amount = new BigDecimal(required(node, "amount"));
            EventStatus status = EventStatus.valueOf(required(node, "status").toUpperCase(Locale.ROOT));
            if (currency.length() != 3 || amount.signum() < 0 || eventId.length() > 180
                || paymentReference.length() > 180) {
                throw new IllegalArgumentException("invalid");
            }
            return new NormalizedPaymentEvent(eventId, paymentReference, orderKey, attemptKey, amount, currency, status);
        } catch (RuntimeException ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Webhook içeriği anlaşılamadı.");
        }
    }

    @Override
    public ProviderPaymentState queryStatus(String providerReference) {
        FakeSession session = providerReference == null ? null : sessions.get(providerReference);
        if (session == null) {
            return new ProviderPaymentState(ProviderStatus.NOT_FOUND, null, null, null, null, null);
        }
        return new ProviderPaymentState(
            session.status(),
            session.status() == ProviderStatus.PENDING ? null : "fakepay_" + session.attemptKey(),
            session.orderKey(),
            session.attemptKey(),
            session.amount(),
            session.currency()
        );
    }

    /**
     * Builds the signed notification the demo "provider" would send for a chosen outcome and
     * remembers the outcome for {@link #queryStatus}. Amount can be overridden by tests only
     * through {@link #sign}.
     */
    public SignedNotification notification(
        String sessionReference,
        String orderKey,
        String attemptKey,
        BigDecimal amount,
        String currency,
        EventStatus status
    ) {
        recordOutcome(sessionReference, orderKey, attemptKey, amount, currency, status);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", "fakeevt_" + UUID.randomUUID());
        body.put("paymentReference", "fakepay_" + attemptKey);
        body.put("orderKey", orderKey);
        body.put("attemptKey", attemptKey);
        body.put("amount", amount.toPlainString());
        body.put("currency", currency);
        body.put("status", status.name());
        byte[] bytes = json.writeValueAsBytes(body);
        return new SignedNotification(bytes, Map.of(SIGNATURE_HEADER, sign(bytes, clock.instant().getEpochSecond())));
    }

    /** Records the provider-side outcome without delivering a webhook (simulates a lost webhook). */
    public void recordOutcome(
        String sessionReference,
        String orderKey,
        String attemptKey,
        BigDecimal amount,
        String currency,
        EventStatus status
    ) {
        ProviderStatus mapped = switch (status) {
            case SUCCEEDED -> ProviderStatus.SUCCEEDED;
            case FAILED -> ProviderStatus.FAILED;
            case CANCELLED -> ProviderStatus.CANCELLED;
        };
        sessions.put(sessionReference, new FakeSession(orderKey, attemptKey, amount, currency, mapped));
    }

    /** Signature header value for an arbitrary body (used by the demo flow and tests). */
    public String sign(byte[] body, long epochSeconds) {
        return "t=" + epochSeconds + ",v1=" + hmac(epochSeconds, body);
    }

    private boolean signatureValid(byte[] body, String header) {
        String timestamp = null;
        String signature = null;
        for (String part : header.split(",")) {
            String[] pair = part.trim().split("=", 2);
            if (pair.length != 2) continue;
            if (pair[0].equals("t")) timestamp = pair[1];
            if (pair[0].equals("v1")) signature = pair[1];
        }
        if (timestamp == null || signature == null) return false;
        long epoch;
        try {
            epoch = Long.parseLong(timestamp);
        } catch (NumberFormatException ex) {
            return false;
        }
        if (Math.abs(clock.instant().getEpochSecond() - epoch) > maxSkewSeconds) return false;
        byte[] expected = hmac(epoch, body).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.UTF_8));
    }

    private String hmac(long epochSeconds, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((epochSeconds + ".").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC hesaplanamadı", ex);
        }
    }

    private static String required(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull() || value.asString().isBlank()) {
            throw new IllegalArgumentException(field);
        }
        return value.asString();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    // ---- refunds (demo only; no money moves) ------------------------------------------------

    /** What the demo provider does with the next refund submissions. */
    public enum RefundBehavior {
        SUCCEED,
        /** Definite decline. */
        FAIL,
        /** Accepted, final outcome arrives later (webhook or query). */
        PENDING,
        /** Refund recorded at the provider but the response is lost (RefundTimeoutException). */
        TIMEOUT_AFTER_ACCEPT,
        /** The request never reaches the provider (RefundTimeoutException, nothing recorded). */
        TIMEOUT_LOST
    }

    private volatile RefundBehavior refundBehavior = RefundBehavior.SUCCEED;
    private final Map<String, FakeRefund> refunds = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger refundCalls = new java.util.concurrent.atomic.AtomicInteger();

    /** Test/demo helper: forgets every refund and counter (a fresh demo provider). */
    public void resetRefunds() {
        refunds.clear();
        refundCalls.set(0);
        refundBehavior = RefundBehavior.SUCCEED;
    }

    public void setRefundBehavior(RefundBehavior behavior) {
        this.refundBehavior = behavior == null ? RefundBehavior.SUCCEED : behavior;
    }

    /** Number of refund submissions that reached {@link #refund} (including replays). */
    public int refundCalls() {
        return refundCalls.get();
    }

    /** Distinct refunds the demo provider holds (idempotency keys). */
    public int refundCount() {
        return refunds.size();
    }

    public BigDecimal refundedTotalFor(String captureReference) {
        return refunds.values().stream()
            .filter(r -> r.captureReference().equals(captureReference) && r.status() != ProviderRefundStatus.FAILED)
            .map(FakeRefund::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public RefundResult refund(String captureReference, BigDecimal amount, String currency, String idempotencyKey) {
        refundCalls.incrementAndGet();
        FakeRefund existing = refunds.get(idempotencyKey);
        if (existing != null) {
            return resultOf(existing);
        }
        RefundBehavior behavior = refundBehavior;
        if (behavior == RefundBehavior.TIMEOUT_LOST) {
            throw new RefundTimeoutException("Demo sağlayıcı zaman aşımı.");
        }
        ProviderRefundStatus status = switch (behavior) {
            case FAIL -> ProviderRefundStatus.FAILED;
            case PENDING -> ProviderRefundStatus.PENDING;
            default -> ProviderRefundStatus.SUCCEEDED;
        };
        String code = status == ProviderRefundStatus.FAILED ? "DEMO_DECLINED" : null;
        if (status != ProviderRefundStatus.FAILED && exceedsCapture(captureReference, amount)) {
            status = ProviderRefundStatus.FAILED;
            code = "EXCEEDS_CAPTURE";
        }
        FakeRefund created = new FakeRefund(
            "fakerf_" + idempotencyKey, captureReference, amount, currency, status, code
        );
        FakeRefund raced = refunds.putIfAbsent(idempotencyKey, created);
        if (raced != null) {
            return resultOf(raced);
        }
        if (behavior == RefundBehavior.TIMEOUT_AFTER_ACCEPT) {
            throw new RefundTimeoutException("Demo sağlayıcı yanıtı alınamadı.");
        }
        return resultOf(created);
    }

    private boolean exceedsCapture(String captureReference, BigDecimal amount) {
        if (captureReference == null || !captureReference.startsWith("fakepay_")) return false;
        String attemptKey = captureReference.substring("fakepay_".length());
        BigDecimal captured = sessions.values().stream()
            .filter(s -> s.attemptKey().equals(attemptKey) && s.status() == ProviderStatus.SUCCEEDED)
            .map(FakeSession::amount)
            .findFirst()
            .orElse(null);
        return captured != null && refundedTotalFor(captureReference).add(amount).compareTo(captured) > 0;
    }

    private static RefundResult resultOf(FakeRefund refund) {
        RefundOutcome outcome = switch (refund.status()) {
            case SUCCEEDED -> RefundOutcome.SUCCEEDED;
            case FAILED -> RefundOutcome.FAILED;
            default -> RefundOutcome.PENDING;
        };
        return new RefundResult(outcome, refund.reference(), refund.failureCode());
    }

    @Override
    public ProviderRefundState queryRefund(String idempotencyKey) {
        FakeRefund refund = idempotencyKey == null ? null : refunds.get(idempotencyKey);
        if (refund == null) {
            return new ProviderRefundState(ProviderRefundStatus.NOT_FOUND, null, null, null, null);
        }
        return new ProviderRefundState(
            refund.status(), refund.reference(), refund.amount(), refund.currency(), refund.failureCode()
        );
    }

    /** Settles a PENDING demo refund without delivering a webhook (simulates a lost webhook). */
    public void settleRefund(String idempotencyKey, RefundOutcome outcome) {
        refunds.computeIfPresent(idempotencyKey, (k, r) -> new FakeRefund(
            r.reference(), r.captureReference(), r.amount(), r.currency(),
            outcome == RefundOutcome.SUCCEEDED ? ProviderRefundStatus.SUCCEEDED : ProviderRefundStatus.FAILED,
            outcome == RefundOutcome.SUCCEEDED ? null : "DEMO_DECLINED"
        ));
    }

    /** Signed refund notification for a refund the demo provider holds; also settles it. */
    public SignedNotification refundNotification(String idempotencyKey, String orderKey, RefundOutcome outcome) {
        return refundNotification(idempotencyKey, orderKey, outcome, null, "fakeevt_" + UUID.randomUUID());
    }

    public SignedNotification refundNotification(
        String idempotencyKey, String orderKey, RefundOutcome outcome, BigDecimal amountOverride, String eventId
    ) {
        FakeRefund refund = refunds.get(idempotencyKey);
        if (refund == null) throw new IllegalStateException("Demo sağlayıcıda bu iade yok.");
        if (outcome != RefundOutcome.PENDING) settleRefund(idempotencyKey, outcome);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "REFUND");
        body.put("eventId", eventId);
        body.put("refundReference", refund.reference());
        body.put("idempotencyKey", idempotencyKey);
        body.put("orderKey", orderKey);
        body.put("amount", (amountOverride == null ? refund.amount() : amountOverride).toPlainString());
        body.put("currency", refund.currency());
        body.put("status", outcome.name());
        byte[] bytes = json.writeValueAsBytes(body);
        return new SignedNotification(bytes, Map.of(SIGNATURE_HEADER, sign(bytes, clock.instant().getEpochSecond())));
    }

    @Override
    public java.util.Optional<NormalizedRefundEvent> verifyAndParseRefund(byte[] rawBody, Map<String, String> headers) {
        String header = headers.get(SIGNATURE_HEADER);
        if (header == null || !signatureValid(rawBody, header)) {
            throw new PaymentException(HttpStatus.UNAUTHORIZED, "Webhook imzası doğrulanamadı.");
        }
        try {
            JsonNode node = json.readTree(rawBody);
            JsonNode type = node.path("type");
            if (type.isMissingNode() || type.isNull() || !"REFUND".equalsIgnoreCase(type.asString())) {
                return java.util.Optional.empty();
            }
            String eventId = required(node, "eventId");
            String reference = required(node, "refundReference");
            String key = required(node, "idempotencyKey");
            String orderKey = required(node, "orderKey");
            String currency = required(node, "currency").toUpperCase(Locale.ROOT);
            BigDecimal amount = new BigDecimal(required(node, "amount"));
            RefundOutcome status = RefundOutcome.valueOf(required(node, "status").toUpperCase(Locale.ROOT));
            if (currency.length() != 3 || amount.signum() < 0 || eventId.length() > 180 || reference.length() > 180
                || status == RefundOutcome.PENDING) {
                throw new IllegalArgumentException("invalid");
            }
            return java.util.Optional.of(new NormalizedRefundEvent(eventId, reference, key, orderKey, amount, currency, status));
        } catch (RuntimeException ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Webhook içeriği anlaşılamadı.");
        }
    }

    private record FakeRefund(
        String reference, String captureReference, BigDecimal amount, String currency,
        ProviderRefundStatus status, String failureCode
    ) {}

    public record SignedNotification(byte[] body, Map<String, String> headers) {}

    private record FakeSession(
        String orderKey, String attemptKey, BigDecimal amount, String currency, ProviderStatus status
    ) {}
}
