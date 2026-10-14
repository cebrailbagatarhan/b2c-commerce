package com.harf29.commerce.carrier;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Demo/test carrier. NOT a real integration: shipments live in memory only, tracking numbers start
 * with "DEMO", the label is a placeholder marked invalid and there is never a public tracking URL.
 * The webhook signature scheme (HMAC-SHA256 over "{timestamp}.{body}") is an invention of this
 * repository, not any carrier's. Startup is refused outside local/preview mode.
 */
public class FakeCarrierGateway implements CarrierGateway {
    public static final String ID = "fake";
    public static final String SIGNATURE_HEADER = "x-fake-carrier-signature";
    public static final String TRACKING_PREFIX = "DEMO";
    private static final int MIN_SECRET_LENGTH = 32;
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");

    public enum Step { SUCCESS, TRANSIENT_FAILURE, TIMEOUT_NOT_STORED, TIMEOUT_STORED, PERMANENT_REJECTION }

    public enum CancelStep { SUCCESS, PERMANENT_REJECTION, TIMEOUT, TRANSIENT_FAILURE }

    private final byte[] secret;
    private final long maxSkewSeconds;
    private final Clock clock;
    private final ObjectMapper json;
    private final Map<String, ShipmentReceipt> byKey = new ConcurrentHashMap<>();
    private final Map<String, String> keyByCarrierId = new ConcurrentHashMap<>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private final Queue<Step> script = new ConcurrentLinkedQueue<>();
    private final Queue<CancelStep> cancelScript = new ConcurrentLinkedQueue<>();
    private final AtomicInteger createCalls = new AtomicInteger();
    private final AtomicInteger queryCalls = new AtomicInteger();
    private final AtomicInteger cancelCalls = new AtomicInteger();
    private final AtomicInteger queryFailures = new AtomicInteger();
    private volatile ShipmentRequest lastRequest;

    public FakeCarrierGateway(String webhookSecret, int maxSkewSeconds, Clock clock, ObjectMapper json) {
        this.secret = webhookSecret.getBytes(StandardCharsets.UTF_8);
        this.maxSkewSeconds = Math.max(1, maxSkewSeconds);
        this.clock = clock;
        this.json = json;
    }

    public static void assertSafeToRun(boolean previewMode, Collection<String> activeProfiles, String webhookSecret) {
        if (!previewMode) {
            throw new IllegalStateException(
                "carrier.provider=fake yalnız yerel/önizleme modunda (account.preview-mode=true) çalışır; "
                    + "üretimde CARRIER_PROVIDER=disabled kalmalıdır."
            );
        }
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "carrier.provider=fake üretim benzeri profil (" + profile + ") ile çalıştırılamaz."
                );
            }
        }
        if (webhookSecret == null || webhookSecret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                "carrier.fake.webhook-secret en az " + MIN_SECRET_LENGTH + " karakter olmalıdır."
            );
        }
    }

    @Override public String providerId() { return ID; }
    @Override public String displayName() { return "DEMO Kargo (örnek)"; }
    @Override public boolean enabled() { return true; }

    // ---- scripting -------------------------------------------------------

    public FakeCarrierGateway script(Step... steps) { script.addAll(List.of(steps)); return this; }
    public FakeCarrierGateway scriptCancel(CancelStep... steps) { cancelScript.addAll(List.of(steps)); return this; }
    public FakeCarrierGateway failNextQueries(int n) { queryFailures.set(n); return this; }

    public void reset() {
        byKey.clear();
        keyByCarrierId.clear();
        cancelled.clear();
        script.clear();
        cancelScript.clear();
        createCalls.set(0);
        queryCalls.set(0);
        cancelCalls.set(0);
        queryFailures.set(0);
        lastRequest = null;
    }

    public ShipmentRequest lastRequest() { return lastRequest; }
    public int createCalls() { return createCalls.get(); }
    public int queryCalls() { return queryCalls.get(); }
    public int cancelCalls() { return cancelCalls.get(); }
    public int shipmentCount() { return byKey.size(); }
    public boolean isCancelled(String carrierShipmentId) { return cancelled.contains(carrierShipmentId); }

    // ---- port ------------------------------------------------------------

    @Override
    public ShipmentReceipt createShipment(ShipmentRequest request) {
        createCalls.incrementAndGet();
        lastRequest = request;
        Step step = script.poll();
        if (step == null) step = Step.SUCCESS;
        switch (step) {
            case TRANSIENT_FAILURE -> throw new TransientCarrierException("Sahte kargo geçici olarak kullanılamıyor.");
            case TIMEOUT_NOT_STORED -> throw new CarrierTimeoutException("Sahte kargo zaman aşımı.");
            case TIMEOUT_STORED -> {
                store(request.idempotencyKey());
                throw new CarrierTimeoutException("Sahte kargo zaman aşımı (sevkiyat oluşmuş olabilir).");
            }
            case PERMANENT_REJECTION -> throw new PermanentCarrierException("Sahte kargo sevkiyatı reddetti.");
            default -> { }
        }
        return store(request.idempotencyKey());
    }

    @Override
    public Optional<ShipmentReceipt> queryShipment(String idempotencyKey, String carrierShipmentId) {
        queryCalls.incrementAndGet();
        if (queryFailures.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            throw new TransientCarrierException("Sahte kargo durum sorgusu başarısız.");
        }
        String key = idempotencyKey != null ? idempotencyKey : keyByCarrierId.get(carrierShipmentId);
        return Optional.ofNullable(key == null ? null : byKey.get(key));
    }

    @Override
    public void cancelShipment(String carrierShipmentId, String idempotencyKey) {
        cancelCalls.incrementAndGet();
        CancelStep step = cancelScript.poll();
        if (step == null) step = CancelStep.SUCCESS;
        switch (step) {
            case PERMANENT_REJECTION -> throw new PermanentCarrierException("Sahte kargo iptali reddetti (paket teslim alınmış).");
            case TIMEOUT -> throw new CarrierTimeoutException("Sahte kargo iptal zaman aşımı.");
            case TRANSIENT_FAILURE -> throw new TransientCarrierException("Sahte kargo geçici olarak kullanılamıyor.");
            default -> cancelled.add(carrierShipmentId);
        }
    }

    @Override
    public NormalizedTrackingEvent verifyAndParseTracking(byte[] rawBody, Map<String, String> headers) {
        String header = headers.get(SIGNATURE_HEADER);
        if (header == null || !signatureValid(rawBody, header)) {
            throw new CarrierWebhookException(401, "Webhook imzası doğrulanamadı.");
        }
        try {
            JsonNode node = json.readTree(rawBody);
            String eventId = required(node, "eventId");
            TrackingStatus status = TrackingStatus.valueOf(required(node, "status").toUpperCase(Locale.ROOT));
            OffsetDateTime occurredAt = OffsetDateTime.parse(required(node, "occurredAt"));
            String carrierId = optional(node, "carrierShipmentId");
            String tracking = optional(node, "trackingNumber");
            if (eventId.length() > 180 || (carrierId == null && tracking == null)) throw new IllegalArgumentException();
            return new NormalizedTrackingEvent(eventId, carrierId, tracking, status, occurredAt, optional(node, "location"));
        } catch (RuntimeException ex) {
            throw new CarrierWebhookException(400, "Webhook içeriği anlaşılamadı.");
        }
    }

    // ---- demo / test signing --------------------------------------------

    public record SignedNotification(byte[] body, Map<String, String> headers) {}

    /** A signed demo tracking notification (the same bytes a real carrier webhook would deliver). */
    public SignedNotification signedEvent(
        String eventId, String carrierShipmentId, TrackingStatus status, OffsetDateTime occurredAt, String location
    ) {
        java.util.LinkedHashMap<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("carrierShipmentId", carrierShipmentId);
        body.put("status", status.name().toLowerCase(Locale.ROOT));
        body.put("occurredAt", occurredAt.toString());
        if (location != null) body.put("location", location);
        byte[] bytes = json.writeValueAsBytes(body);
        return new SignedNotification(bytes, Map.of(SIGNATURE_HEADER, sign(bytes, clock.instant().getEpochSecond())));
    }

    public String sign(byte[] body, long epochSeconds) {
        return "t=" + epochSeconds + ",v1=" + hmac(epochSeconds, body);
    }

    // ---- internals -------------------------------------------------------

    private ShipmentReceipt store(String idempotencyKey) {
        return byKey.computeIfAbsent(idempotencyKey, key -> {
            String digest = sha256Hex(key);
            String carrierId = "demo-shp-" + digest.substring(0, 12);
            String tracking = TRACKING_PREFIX + numeric(digest, 12);
            keyByCarrierId.put(carrierId, key);
            return new ShipmentReceipt(carrierId, tracking, LabelFormat.PDF, placeholderLabel(tracking), null);
        });
    }

    private static String numeric(String hex, int digits) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; out.length() < digits; i++) {
            out.append(Character.digit(hex.charAt(i % hex.length()), 16) % 10);
        }
        return out.toString();
    }

    /**
     * Minimal single-page PDF (Helvetica). The first line uses a /Differences encoding so the Turkish
     * letters render; an ASCII line repeats the warning so it survives any viewer. Holds no recipient data.
     */
    static byte[] placeholderLabel(String trackingNumber) {
        String stream = "BT /F1 20 Tf 40 780 Td (\\200RNEK \\203 GE\\201ERS\\202Z ET\\202KET) Tj ET\n"
            + "BT /F1 14 Tf 40 750 Td (ORNEK - GECERSIZ ETIKET - gercek bir gonderi degildir) Tj ET\n"
            + "BT /F1 12 Tf 40 720 Td (DEMO kargo etiketi - takip no: " + trackingNumber + ") Tj ET\n";
        String[] objects = {
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 420 595] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>",
            "<< /Length " + stream.length() + " >>\nstream\n" + stream + "endstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding << /Type /Encoding "
                + "/BaseEncoding /WinAnsiEncoding /Differences [128 /Odieresis /Ccedilla /Idotaccent /emdash] >> >>"
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] offsets = new int[objects.length];
        write(out, "%PDF-1.4\n");
        for (int i = 0; i < objects.length; i++) {
            offsets[i] = out.size();
            write(out, (i + 1) + " 0 obj\n" + objects[i] + "\nendobj\n");
        }
        int xref = out.size();
        StringBuilder table = new StringBuilder("xref\n0 " + (objects.length + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) table.append(String.format("%010d 00000 n \n", offset));
        table.append("trailer\n<< /Size ").append(objects.length + 1).append(" /Root 1 0 R >>\nstartxref\n")
            .append(xref).append("\n%%EOF\n");
        write(out, table.toString());
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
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

    private static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String required(JsonNode node, String field) {
        String value = optional(node, field);
        if (value == null) throw new IllegalArgumentException(field);
        return value;
    }

    private static String optional(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        String text = value.asString();
        return text == null || text.isBlank() ? null : text.trim();
    }
}
