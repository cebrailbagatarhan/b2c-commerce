package com.harf29.commerce.carrier;

import com.harf29.commerce.carrier.CarrierGateway.CarrierWebhookException;
import com.harf29.commerce.carrier.CarrierGateway.NormalizedTrackingEvent;
import com.harf29.commerce.carrier.CarrierGateway.TrackingStatus;
import com.harf29.commerce.notification.NotificationService;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import java.net.URI;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Applies carrier information to the existing {@code commerce_shipments} / order model, so customer
 * tracking, cancellation guards and notifications keep working unchanged. Shipment status only moves
 * forward (PREPARING -> SHIPPED -> DELIVERED); a late or replayed event can never move it back, and
 * each customer notification is keyed so it is enqueued at most once.
 *
 * <p>Status mapping: CREATED -> no change (shipment is PREPARING since the label exists);
 * PICKED_UP / IN_TRANSIT / OUT_FOR_DELIVERY -> SHIPPED; DELIVERED -> DELIVERED;
 * DELIVERY_FAILED / RETURNED_TO_SENDER -> no shipment status change, recorded in the timeline and
 * as an order event for staff.
 */
@Service
public class CarrierTrackingService {
    private static final Map<String, Integer> RANK = Map.of("PREPARING", 0, "SHIPPED", 1, "DELIVERED", 2);

    private final JdbcTemplate jdbc;
    private final OrderHistoryRepository history;
    private final NotificationService notifications;
    private final ObjectMapper json;

    public CarrierTrackingService(
        JdbcTemplate jdbc,
        OrderHistoryRepository history,
        NotificationService notifications,
        ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.history = history;
        this.notifications = notifications;
        this.json = json;
    }

    public record Advance(long shipmentId, boolean advanced, String status) {}

    /**
     * Forward-only upsert of the customer-visible package. The caller holds the order row lock.
     * {@code reviveCancelled} is true only when a cancelled package is deliberately shipped again.
     */
    @Transactional
    public Advance advanceShipment(
        long orderId, String packageKey, String carrierName, String trackingNumber, String publicUrl,
        String target, boolean reviveCancelled
    ) {
        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        List<Object[]> existing = jdbc.query(
            "select id, status from commerce_shipments where order_id = ? and package_key = ? for update",
            (rs, n) -> new Object[] {rs.getLong(1), rs.getString(2)}, orderId, packageKey);
        long id;
        boolean advanced;
        String status;
        if (existing.isEmpty()) {
            id = jdbc.queryForObject("""
                insert into commerce_shipments(order_id, package_key, carrier_name, tracking_number, tracking_url,
                                               status, shipped_at, delivered_at)
                values (?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, orderId, packageKey, carrierName, trackingNumber, publicUrl, target,
                rank(target) >= 1 ? now : null, rank(target) >= 2 ? now : null);
            advanced = true;
            status = target;
        } else {
            id = (Long) existing.getFirst()[0];
            String current = (String) existing.getFirst()[1];
            if ("CANCELLED".equals(current) && reviveCancelled) {
                jdbc.update("""
                    update commerce_shipments set status = ?, carrier_name = ?, tracking_number = ?, tracking_url = ?,
                        shipped_at = null, delivered_at = null, updated_at = now() where id = ?
                    """, target, carrierName, trackingNumber, publicUrl, id);
                advanced = true;
                status = target;
            } else if (!"CANCELLED".equals(current) && rank(target) > rank(current)) {
                jdbc.update("""
                    update commerce_shipments
                    set status = ?, carrier_name = ?,
                        tracking_number = coalesce(?, tracking_number), tracking_url = coalesce(?, tracking_url),
                        shipped_at = case when ? >= 1 then coalesce(shipped_at, ?) else shipped_at end,
                        delivered_at = case when ? >= 2 then coalesce(delivered_at, ?) else delivered_at end,
                        updated_at = now()
                    where id = ?
                    """, target, carrierName, trackingNumber, publicUrl, rank(target), now, rank(target), now, id);
                advanced = true;
                status = target;
            } else {
                advanced = false;
                status = current;
            }
        }
        if (advanced) {
            history.updateFulfilment(orderId);
            history.addEvent(orderId, "SHIPMENT_" + status, "PROVIDER", message(status),
                json.writeValueAsString(Map.of("packageKey", packageKey, "carrierName", carrierName,
                    "trackingNumber", trackingNumber == null ? "" : trackingNumber)));
            // PREPARING is not mailed: the order is already "being prepared" for the customer.
            if (rank(target) >= 1) {
                notifications.enqueueOrderEvent(orderId, "SHIPMENT_" + status,
                    "SHIPMENT:" + packageKey + ":" + status,
                    Map.of("packageKey", packageKey, "carrierName", carrierName,
                        "trackingNumber", trackingNumber == null ? "" : trackingNumber));
            }
        }
        return new Advance(id, advanced, status);
    }

    private static int rank(String status) { return RANK.getOrDefault(status, -1); }

    private static String message(String status) {
        return switch (status) {
            case "PREPARING" -> "Kargo kaydı oluşturuldu; paket hazırlanıyor.";
            case "SHIPPED" -> "Paket taşıyıcıya teslim edildi.";
            case "DELIVERED" -> "Paket teslim edildi.";
            default -> "Paket durumu güncellendi.";
        };
    }

    // ---- webhook pipeline ------------------------------------------------

    public record ProcessResult(String outcome, boolean duplicate) {}

    /**
     * Dedup row and domain effect commit in one transaction. Unknown shipments are answered with 409
     * and NOT stored, so a carrier that retries can still be matched once our own record exists
     * (e.g. the notification overtook a creation call that timed out).
     */
    @Transactional
    public ProcessResult process(String provider, NormalizedTrackingEvent event, String source, String payloadHash) {
        List<long[]> found = jdbc.query("""
            select id, order_id from carrier_shipments
            where provider = ?
              and ((?::varchar is not null and carrier_shipment_id = ?::varchar)
                or (?::varchar is not null and tracking_number = ?::varchar))
            order by id limit 1
            """, (rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)},
            provider, event.carrierShipmentId(), event.carrierShipmentId(), event.trackingNumber(), event.trackingNumber());
        if (found.isEmpty()) {
            throw new CarrierWebhookException(409, "Sevkiyat bu sistemde henüz tanınmıyor; sonra yeniden deneyin.");
        }
        long rowId = found.getFirst()[0];
        long orderId = found.getFirst()[1];
        // Same lock order as the request/cancel paths: order row first, then the carrier row.
        jdbc.queryForObject("select id from commerce_orders where id = ? for update", Long.class, orderId);
        Locked row = jdbc.queryForObject("""
            select status, package_key, tracking_number, public_tracking_url, tracking_status, tracking_status_at
            from carrier_shipments where id = ? for update
            """, (rs, n) -> new Locked(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getObject(6, OffsetDateTime.class)), rowId);

        int inserted = jdbc.update("""
            insert into carrier_tracking_events(provider, provider_event_id, carrier_shipment_row_id,
                normalized_status, occurred_at, location, source, payload_hash)
            values (?, ?, ?, ?, ?, ?, ?, ?) on conflict (provider, provider_event_id) do nothing
            """, provider, event.providerEventId(), rowId, event.status().name(), event.occurredAt(),
            sanitizeLocation(event.location()), source, payloadHash);
        if (inserted == 0) return new ProcessResult("DUPLICATE", true);

        String outcome;
        if (!"CREATED".equals(row.status)) {
            outcome = "IGNORED_NOT_ACTIVE";
        } else {
            boolean newer = row.trackingStatusAt == null
                || event.occurredAt().isAfter(row.trackingStatusAt)
                || (event.occurredAt().isEqual(row.trackingStatusAt)
                    && event.status().ordinal() > TrackingStatus.valueOf(row.trackingStatus).ordinal());
            if (newer) {
                jdbc.update("""
                    update carrier_shipments set tracking_status = ?, tracking_status_at = ?, updated_at = now()
                    where id = ?
                    """, event.status().name(), event.occurredAt(), rowId);
            }
            String target = switch (event.status()) {
                case PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY -> "SHIPPED";
                case DELIVERED -> "DELIVERED";
                default -> null;
            };
            outcome = newer ? "APPLIED" : "APPLIED_OUT_OF_ORDER";
            if (target != null) {
                advanceShipment(orderId, row.packageKey, carrierNameOf(rowId), row.trackingNumber, row.publicUrl,
                    target, false);
            } else if (event.status() == TrackingStatus.DELIVERY_FAILED
                || event.status() == TrackingStatus.RETURNED_TO_SENDER) {
                history.addEvent(orderId, "CARRIER_" + event.status().name(), "PROVIDER",
                    event.status() == TrackingStatus.DELIVERY_FAILED
                        ? "Teslimat denemesi başarısız oldu." : "Paket göndericiye iade ediliyor.",
                    json.writeValueAsString(Map.of("packageKey", row.packageKey)));
            }
        }
        jdbc.update("update carrier_tracking_events set outcome = ? where provider = ? and provider_event_id = ?",
            outcome, provider, event.providerEventId());
        return new ProcessResult(outcome, false);
    }

    private record Locked(String status, String packageKey, String trackingNumber, String publicUrl,
                          String trackingStatus, OffsetDateTime trackingStatusAt) {}

    private String carrierNameOf(long rowId) {
        return jdbc.queryForObject("""
            select coalesce(s.carrier_name, c.provider) from carrier_shipments c
            left join commerce_shipments s on s.id = c.shipment_id where c.id = ?
            """, String.class, rowId);
    }

    public static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Carrier-supplied place text: letters, digits and basic punctuation only, at most 120 characters. */
    public static String sanitizeLocation(String raw) {
        if (raw == null) return null;
        String cleaned = raw.replaceAll("[^\\p{L}\\p{N} .,/()\\-]", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return null;
        return cleaned.length() > 120 ? cleaned.substring(0, 120).trim() : cleaned;
    }

    public static String publicUrlOrNull(String url) {
        if (url == null || url.isBlank() || url.length() > 500) return null;
        try {
            URI uri = URI.create(url.trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null ? url.trim() : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    // ---- customer timeline ----------------------------------------------

    public record TimelineEntry(String packageKey, String status, String label, OffsetDateTime occurredAt, String location) {}

    public static String label(TrackingStatus status) {
        return switch (status) {
            case CREATED -> "Kargo kaydı oluşturuldu";
            case PICKED_UP -> "Kargo firması paketi teslim aldı";
            case IN_TRANSIT -> "Paket yolda";
            case OUT_FOR_DELIVERY -> "Paket dağıtımda";
            case DELIVERED -> "Paket teslim edildi";
            case DELIVERY_FAILED -> "Teslimat denemesi başarısız oldu";
            case RETURNED_TO_SENDER -> "Paket göndericiye iade ediliyor";
        };
    }

    /** Normalized carrier events of an order, oldest first; empty for manually tracked orders. */
    @Transactional(readOnly = true)
    public List<TimelineEntry> timeline(long orderId) {
        return jdbc.query("""
            select c.package_key, e.normalized_status, e.occurred_at, e.location
            from carrier_tracking_events e join carrier_shipments c on c.id = e.carrier_shipment_row_id
            where c.order_id = ? and c.status = 'CREATED'
            order by e.occurred_at, e.id
            """, (rs, n) -> {
            TrackingStatus status = TrackingStatus.valueOf(rs.getString(2));
            return new TimelineEntry(rs.getString(1), status.name(), label(status),
                rs.getObject(3, OffsetDateTime.class), rs.getString(4));
        }, orderId);
    }
}
