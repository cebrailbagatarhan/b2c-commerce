package com.harf29.commerce.carrier;

import com.harf29.commerce.carrier.CarrierGateway.LabelFormat;
import com.harf29.commerce.carrier.CarrierGateway.Recipient;
import com.harf29.commerce.carrier.CarrierGateway.Sender;
import com.harf29.commerce.carrier.CarrierGateway.ShipmentReceipt;
import com.harf29.commerce.carrier.CarrierGateway.ShipmentRequest;
import com.harf29.commerce.carrier.CarrierGateway.PermanentCarrierException;
import com.harf29.commerce.notification.NotificationQueueService;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.storage.PrivateDocumentKeys;
import com.harf29.commerce.storage.PrivateDocumentStore;
import com.harf29.commerce.storage.PrivateDocumentStores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * State machine of {@code carrier_shipments}. Creating a shipment is a durable job (like the ERP
 * export): the staff action only records the request in a short transaction; {@link CarrierWorker}
 * calls the carrier outside any transaction. A synchronous call was rejected because a carrier
 * timeout would either hold a DB transaction and the order row lock open or leave the outcome
 * unknown with nothing to recover from; the job row carries the idempotency key, the lease and the
 * "outcome unknown" flag that make a timeout recoverable by a status query instead of a second shipment.
 */
@Service
public class CarrierShipmentService {
    public static final String DEFAULT_PACKAGE = "pkg-1";
    static final int LABEL_MAX_BYTES = 512 * 1024;
    private static final Pattern PACKAGE_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final String TARGET = "CARRIER_SHIPMENT";

    private final JdbcTemplate jdbc;
    private final CarrierProperties properties;
    private final CarrierGateway gateway;
    private final StaffAuditRepository audit;
    private final CarrierTrackingService tracking;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final PrivateDocumentStores stores;
    private static final Logger storageLog = LoggerFactory.getLogger(CarrierShipmentService.class);

    public CarrierShipmentService(
        JdbcTemplate jdbc,
        CarrierProperties properties,
        CarrierGateway gateway,
        StaffAuditRepository audit,
        CarrierTrackingService tracking,
        ObjectMapper json,
        PlatformTransactionManager transactionManager,
        PrivateDocumentStores stores
    ) {
        this.stores = stores;
        this.tx = new TransactionTemplate(transactionManager);
        this.jdbc = jdbc;
        this.properties = properties;
        this.gateway = gateway;
        this.audit = audit;
        this.tracking = tracking;
        this.json = json;
    }

    // ---- request ---------------------------------------------------------

    public record RequestInput(String packageKey, Integer parcelCount, BigDecimal desi, BigDecimal weightKg) {}

    /**
     * "Kargoya ver": records one carrier shipment per (order, package). Repeating the call (double
     * click, retry after a lost response, concurrent staff) returns the existing record. Requires
     * a paid, not yet shipped order whose warehouse task is PAKETLENDI.
     */
    @Transactional
    public OrderView request(long staffId, String orderKey, RequestInput in) {
        if (!gateway.enabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kargo entegrasyonu etkin değil; kargo bilgisi sipariş ekranından elle girilir.");
        }
        String packageKey = in == null || in.packageKey() == null || in.packageKey().isBlank()
            ? DEFAULT_PACKAGE : in.packageKey().trim();
        if (!PACKAGE_KEY.matcher(packageKey).matches()) throw bad("Paket anahtarı geçersiz.");
        int parcels = in == null || in.parcelCount() == null ? 1 : in.parcelCount();
        if (parcels < 1 || parcels > 99) throw bad("Koli sayısı 1 ile 99 arasında olmalıdır.");
        BigDecimal desi = in == null ? null : in.desi();
        BigDecimal weight = in == null ? null : in.weightKg();
        if (desi == null && weight == null) throw bad("Desi veya ağırlık (kg) girilmelidir.");
        if (desi != null && (desi.signum() <= 0 || desi.compareTo(new BigDecimal("9999")) > 0 || desi.scale() > 2)) {
            throw bad("Desi 0'dan büyük, en fazla 9999 ve en çok 2 ondalıklı olmalıdır.");
        }
        if (weight != null && (weight.signum() <= 0 || weight.compareTo(new BigDecimal("9999")) > 0 || weight.scale() > 3)) {
            throw bad("Ağırlık 0'dan büyük, en fazla 9999 kg ve en çok 3 ondalıklı olmalıdır.");
        }

        Ord order = lockOrder(orderKey);
        if (!"PAID".equals(order.status) || !List.of("UNFULFILLED", "PREPARING").contains(order.fulfilment)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Sipariş kargoya vermek için uygun değil (ödenmemiş, iptal edilmiş veya sevk edilmiş).");
        }
        String task = jdbc.query("select status from fulfilment_tasks where order_id = ?",
            (rs, n) -> rs.getString(1), order.id).stream().findFirst().orElse("BEKLIYOR");
        if (!"PAKETLENDI".equals(task)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Kargoya vermeden önce sipariş paketlenmiş olmalıdır.");
        }

        Optional<Existing> existing = jdbc.query(
            "select id, status, generation from carrier_shipments where order_id = ? and package_key = ? for update",
            (rs, n) -> new Existing(rs.getLong(1), rs.getString(2), rs.getInt(3)), order.id, packageKey)
            .stream().findFirst();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("packageKey", packageKey);
        metadata.put("parcelCount", parcels);
        if (desi != null) metadata.put("desi", desi);
        if (weight != null) metadata.put("weightKg", weight);
        if (existing.isEmpty()) {
            String key = idempotencyKey(orderKey, packageKey, 1);
            jdbc.update("""
                insert into carrier_shipments(order_id, package_key, generation, idempotency_key, provider, parcel_count,
                                              desi, weight_kg, requested_by_staff_id)
                values (?, ?, 1, ?, ?, ?, ?, ?, ?)
                """, order.id, packageKey, key, gateway.providerId(), parcels, desi, weight, staffId);
            audit.record(staffId, "carrier_shipment.request", TARGET, orderKey, metadata);
        } else if ("CANCELLED".equals(existing.get().status)) {
            int generation = existing.get().generation + 1;
            jdbc.update("""
                update carrier_shipments
                set generation = ?, idempotency_key = ?, provider = ?, status = 'PENDING', tracking_status = null,
                    tracking_status_at = null, parcel_count = ?, desi = ?, weight_kg = ?, carrier_shipment_id = null,
                    tracking_number = null, public_tracking_url = null, label_format = null, label_content = null,
                    label_storage_backend = null, label_storage_key = null, label_sha256 = null, label_created_at = null, attempts = 0, next_attempt_at = now(),
                    locked_at = null, locked_by = null, lease_expires_at = null, outcome_unknown = false,
                    last_error = null, requested_by_staff_id = ?, updated_at = now()
                where id = ?
                """, generation, idempotencyKey(orderKey, packageKey, generation), gateway.providerId(), parcels, desi,
                weight, staffId, existing.get().id);
            audit.record(staffId, "carrier_shipment.request", TARGET, orderKey, metadata);
        }
        return view(orderKey);
    }

    private record Existing(long id, String status, int generation) {}

    static String idempotencyKey(String orderKey, String packageKey, int generation) {
        return "b2c:" + orderKey + ":" + packageKey + ":g" + generation;
    }

    // ---- worker side -----------------------------------------------------

    public record Claimed(
        long id, long orderId, String orderKey, String packageKey, String idempotencyKey, int attempts,
        boolean outcomeUnknown, String workerId, int parcelCount, BigDecimal desi, BigDecimal weightKg
    ) {}

    /**
     * Claims the next due job with SKIP LOCKED (due rows are compared with the database clock, the
     * same clock that wrote next_attempt_at). A recovered IN_PROGRESS job is marked outcome_unknown
     * because the dead worker may have reached the carrier.
     */
    @Transactional
    public Optional<Claimed> claim(String workerId) {
        int lease = Math.max(5, properties.getLeaseSeconds());
        List<Claimed> rows = jdbc.query("""
            with c as materialized (
                select id from carrier_shipments
                where (status in ('PENDING', 'FAILED') and next_attempt_at <= now())
                   or (status = 'IN_PROGRESS' and lease_expires_at < now())
                order by next_attempt_at, id
                for update skip locked
                limit 1
            )
            update carrier_shipments j
            set attempts = j.attempts + 1,
                outcome_unknown = j.outcome_unknown or j.status = 'IN_PROGRESS',
                status = 'IN_PROGRESS',
                locked_at = now(), locked_by = ?,
                lease_expires_at = now() + make_interval(secs => ?),
                last_attempt_at = now(), updated_at = now()
            from c
            where j.id = c.id
            returning j.id, j.order_id, j.package_key, j.idempotency_key, j.attempts, j.outcome_unknown,
                      j.parcel_count, j.desi, j.weight_kg,
                      (select order_key from commerce_orders where id = j.order_id) as order_key
            """,
            (rs, n) -> new Claimed(rs.getLong("id"), rs.getLong("order_id"), rs.getString("order_key"),
                rs.getString("package_key"), rs.getString("idempotency_key"), rs.getInt("attempts"),
                rs.getBoolean("outcome_unknown"), workerId, rs.getInt("parcel_count"),
                rs.getBigDecimal("desi"), rs.getBigDecimal("weight_kg")),
            workerId, (double) lease);
        if (rows.isEmpty()) return Optional.empty();
        Claimed claimed = rows.getFirst();
        if (claimed.attempts() > Math.max(1, properties.getMaxAttempts())) {
            jdbc.update("""
                update carrier_shipments
                set status = 'DEAD', locked_at = null, locked_by = null, lease_expires_at = null,
                    last_error = 'Deneme hakkı bitti (işçi yarıda kesildi).', updated_at = now()
                where id = ? and locked_by = ? and status = 'IN_PROGRESS'
                """, claimed.id(), workerId);
            return Optional.empty();
        }
        return Optional.of(claimed);
    }

    @Transactional
    public boolean extendLease(Claimed claimed) {
        return jdbc.update("""
            update carrier_shipments set lease_expires_at = now() + make_interval(secs => ?), updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, (double) Math.max(5, properties.getLeaseSeconds()), claimed.id(), claimed.workerId()) == 1;
    }

    /**
     * Builds the carrier request from the order's address snapshot (never the live address book).
     * The recipient is passed to the carrier through the port only and is never logged.
     */
    @Transactional(readOnly = true)
    public ShipmentRequest buildRequest(Claimed claimed) {
        record OrderRow(String status, String fulfilment, String snapshot) {}
        OrderRow order = jdbc.queryForObject("""
            select status, fulfilment_status, shipping_address_snapshot::text from commerce_orders where id = ?
            """, (rs, n) -> new OrderRow(rs.getString(1), rs.getString(2), rs.getString(3)), claimed.orderId());
        if (!"PAID".equals(order.status) || !List.of("UNFULFILLED", "PREPARING").contains(order.fulfilment)) {
            throw new PermanentCarrierException("Sipariş artık kargoya verilemez (iptal edilmiş veya sevk edilmiş).");
        }
        JsonNode a = json.readTree(order.snapshot);
        String name = text(a, "recipientName");
        String line1 = text(a, "addressLine1");
        String city = text(a, "city");
        String phone = text(a, "phone");
        if (name == null || line1 == null || city == null || phone == null) {
            throw new PermanentCarrierException("Teslimat adresi eksik (alıcı adı, telefon, adres veya şehir).");
        }
        CarrierProperties.Sender s = properties.getSender();
        return new ShipmentRequest(
            claimed.idempotencyKey(), claimed.orderKey(), claimed.packageKey(),
            new Sender(s.getCompanyName(), s.getAddressLine(), s.getDistrict(), s.getCity(), s.getPostalCode(), s.getPhone()),
            new Recipient(name, phone, line1, text(a, "addressLine2"), text(a, "district"), city, text(a, "postalCode")),
            claimed.parcelCount(), claimed.desi(), claimed.weightKg(), false);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) return null;
        String text = value.asString();
        return text == null || text.isBlank() ? null : text.trim();
    }

    @Transactional
    public boolean finishCreated(Claimed claimed, ShipmentReceipt receipt) {
        // Same lock order as every other path: the order row first, then the carrier row.
        jdbc.queryForObject("select id from commerce_orders where id = ? for update", Long.class, claimed.orderId());
        byte[] label = receipt.labelContent();
        String note = null;
        if (label != null && label.length > LABEL_MAX_BYTES) {
            label = null;
            note = "Etiket 512 KiB sınırını aştığı için saklanmadı.";
        }
        LabelFormat format = label == null ? null : receipt.labelFormat();
        if (format == null) label = null;
        String publicUrl = CarrierTrackingService.publicUrlOrNull(receipt.publicTrackingUrl());
        String labelKey = label == null ? null : PrivateDocumentKeys.carrierLabel(claimed.id());
        PrivateDocumentStore labelStore = label == null ? null : stores.active();
        boolean inline = labelStore == null || stores.activeIsInline();
        if (labelStore != null && !inline) {
            // Object first, row second; the key is deterministic per shipment row, so a retry overwrites it.
            labelStore.put(labelKey, "PDF".equals(format.name()) ? "application/pdf" : "application/octet-stream", label);
        }
        int updated = jdbc.update("""
            update carrier_shipments
            set status = 'CREATED', carrier_shipment_id = ?, tracking_number = ?, public_tracking_url = ?,
                label_format = ?, label_content = ?::bytea, label_storage_backend = ?, label_storage_key = ?,
                label_sha256 = ?, label_created_at = case when ? then now() else null end,
                outcome_unknown = false, last_error = ?, next_attempt_at = now(),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, receipt.carrierShipmentId(), receipt.trackingNumber(), publicUrl,
            format == null ? null : format.name(), inline ? label : null,
            labelStore == null ? null : labelStore.backend(), labelKey,
            label == null ? null : CarrierTrackingService.sha256(label),
            label != null, note, claimed.id(), claimed.workerId());
        if (updated != 1) {
            if (labelStore != null && !inline) deleteQuietly(labelStore, labelKey);
            return false;
        }
        var advance = tracking.advanceShipment(claimed.orderId(), claimed.packageKey(), gateway.displayName(),
            receipt.trackingNumber(), publicUrl, "PREPARING", true);
        jdbc.update("update carrier_shipments set shipment_id = ? where id = ?", advance.shipmentId(), claimed.id());
        return true;
    }

    /** Failed attempt: permanent or exhausted becomes DEAD (operator retry), otherwise FAILED with backoff. */
    @Transactional
    public String finishFailure(Claimed claimed, Throwable error, boolean permanent, boolean outcomeUnknown) {
        boolean dead = permanent || claimed.attempts() >= Math.max(1, properties.getMaxAttempts());
        long delay = backoffSeconds(claimed.attempts());
        String status = dead ? "DEAD" : "FAILED";
        jdbc.update("""
            update carrier_shipments
            set status = ?, outcome_unknown = ?, last_error = ?,
                next_attempt_at = now() + make_interval(secs => ?),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, status, outcomeUnknown, NotificationQueueService.sanitizeError(error), (double) delay,
            claimed.id(), claimed.workerId());
        return status;
    }

    long backoffSeconds(int attempts) {
        long base = Math.max(1, properties.getBackoffBaseSeconds());
        long max = Math.max(base, properties.getBackoffMaxSeconds());
        long delay = base;
        for (int i = 1; i < attempts && delay < max; i++) delay = Math.min(max, delay * 2);
        return delay;
    }

    // ---- retry / cancel / label -----------------------------------------

    /** FAILED/DEAD/PENDING becomes immediately due; a DEAD job gets a fresh attempt budget. Audited when it changes. */
    @Transactional
    public OrderView retry(long staffId, String orderKey, String packageKey) {
        Ord order = lockOrder(orderKey);
        Row row = lockRow(order.id, packageKey);
        if (List.of("FAILED", "DEAD").contains(row.status)
            || ("PENDING".equals(row.status) && !row.dueNow)) {
            jdbc.update("""
                update carrier_shipments
                set status = 'PENDING', next_attempt_at = now(), attempts = case when status = 'DEAD' then 0 else attempts end,
                    updated_at = now()
                where id = ?
                """, row.id);
            audit.record(staffId, "carrier_shipment.retry", TARGET, orderKey,
                Map.of("packageKey", packageKey, "previousStatus", row.status));
        }
        return view(orderKey);
    }

    /**
     * Cancels before the carrier picked the package up. The carrier call runs outside any
     * transaction; CANCEL_REQUESTED marks the in-between state and cancelling again is safe because
     * {@link CarrierGateway#cancelShipment} is idempotent.
     */
    public OrderView cancel(long staffId, String orderKey, String packageKey) {
        Row row = tx.execute(status -> beginCancel(orderKey, packageKey));
        if (row == null) return view(orderKey);
        if (row.carrierShipmentId == null) {
            // Never reached the carrier: nothing to cancel there.
            return tx.execute(status -> finishCancel(staffId, orderKey, packageKey, row.id, row.orderId));
        }
        try {
            gateway.cancelShipment(row.carrierShipmentId, row.idempotencyKey);
        } catch (PermanentCarrierException refused) {
            tx.executeWithoutResult(status -> revertCancel(row.id, NotificationQueueService.sanitizeError(refused)));
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kargo firması iptali kabul etmedi; paket kargo firmasında olabilir.");
        } catch (CarrierGateway.CarrierTimeoutException timeout) {
            tx.executeWithoutResult(status -> setError(row.id, "İptal isteği zaman aşımına uğradı; sonuç belirsiz, tekrar iptal edin."));
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Kargo firmasına ulaşılamadı; iptal sonucu belirsiz. Aynı iptali tekrar deneyin.");
        } catch (RuntimeException failure) {
            tx.executeWithoutResult(status -> revertCancel(row.id, NotificationQueueService.sanitizeError(failure)));
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Kargo firmasına ulaşılamadı; iptal yapılamadı.");
        }
        return tx.execute(status -> finishCancel(staffId, orderKey, packageKey, row.id, row.orderId));
    }

    private Row beginCancel(String orderKey, String packageKey) {
        Ord order = lockOrder(orderKey);
        Row row = lockRow(order.id, packageKey);
        switch (row.status) {
            case "CANCELLED" -> { return null; }
            case "IN_PROGRESS" -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kargo kaydı şu anda işleniyor; birkaç saniye sonra tekrar deneyin.");
            case "PENDING", "FAILED", "DEAD" -> {
                if (row.outcomeUnknown) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Kargo kaydının sonucu belirsiz; önce yeniden deneyip durumu netleştirin.");
                }
                return row;
            }
            default -> {
                if (!"CANCEL_REQUESTED".equals(row.status)) {
                    boolean untouched = row.trackingStatus == null || "CREATED".equals(row.trackingStatus);
                    boolean preparing = "PREPARING".equals(jdbc.query(
                        "select status from commerce_shipments where id = ?", (rs, n) -> rs.getString(1), row.shipmentId)
                        .stream().findFirst().orElse("PREPARING"));
                    if (!untouched || !preparing) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Paket kargo firması tarafından teslim alındığı için iptal edilemez.");
                    }
                    jdbc.update("update carrier_shipments set status = 'CANCEL_REQUESTED', updated_at = now() where id = ?",
                        row.id);
                }
                return row;
            }
        }
    }

    private OrderView finishCancel(long staffId, String orderKey, String packageKey, long rowId, long orderId) {
        jdbc.queryForObject("select id from commerce_orders where id = ? for update", Long.class, orderId);
        List<String[]> oldLabel = jdbc.query("select label_storage_backend, label_storage_key from carrier_shipments "
            + "where id = ? and label_storage_backend = 's3'", (rs, n) -> new String[] {rs.getString(1), rs.getString(2)}, rowId);
        int changed = jdbc.update("""
            update carrier_shipments
            set status = 'CANCELLED', label_format = null, label_content = null, label_storage_backend = null,
                label_storage_key = null, label_sha256 = null,
                label_created_at = null, outcome_unknown = false, last_error = null, updated_at = now()
            where id = ? and status <> 'CANCELLED'
            """, rowId);
        if (changed == 1) {
            jdbc.update("update commerce_shipments set status = 'CANCELLED', updated_at = now() "
                + "where order_id = ? and package_key = ? and status = 'PREPARING'", orderId, packageKey);
            // No live package left: the order is back to "not fulfilled yet" for the customer.
            jdbc.update("""
                update commerce_orders o set fulfilment_status = 'UNFULFILLED', updated_at = now()
                where o.id = ? and o.fulfilment_status = 'PREPARING'
                  and not exists (select 1 from commerce_shipments s where s.order_id = o.id and s.status <> 'CANCELLED')
                """, orderId);
            audit.record(staffId, "carrier_shipment.cancel", TARGET, orderKey, Map.of("packageKey", packageKey));
            // A cancelled package must not keep its label (recipient address) in the bucket either.
            // After commit, so a rolled-back cancel never loses a label that is still referenced.
            for (String[] old : oldLabel) com.harf29.commerce.storage.PrivateDocumentCleanup.deleteAfterCommit(stores, old[0], old[1]);
        }
        return view(orderKey);
    }

    private void revertCancel(long rowId, String message) {
        jdbc.update("""
            update carrier_shipments
            set status = case when carrier_shipment_id is null then status else 'CREATED' end,
                last_error = ?, updated_at = now()
            where id = ? and status = 'CANCEL_REQUESTED'
            """, message, rowId);
    }

    private void setError(long rowId, String message) {
        jdbc.update("update carrier_shipments set last_error = ?, updated_at = now() where id = ?", message, rowId);
    }

    private static void deleteQuietly(PrivateDocumentStore store, String key) {
        try {
            store.delete(key);
        } catch (RuntimeException e) {
            storageLog.warn("Kargo etiketi depodan silinemedi ({}); kayıt zaten temizlendi.", e.getClass().getSimpleName());
        }
    }

    public record Label(String format, byte[] content, String fileName) {}

    /** Label bytes for download; staff roles are enforced by the controller. Audited. */
    @Transactional
    public Label label(long staffId, String orderKey, String packageKey) {
        Label label = jdbc.query("""
            select c.label_format, c.label_content, c.tracking_number, c.label_storage_backend, c.label_storage_key
            from carrier_shipments c join commerce_orders o on o.id = c.order_id
            where o.order_key = ? and c.package_key = ? and c.status in ('CREATED', 'CANCEL_REQUESTED')
              and (c.label_content is not null or c.label_storage_backend = 's3')
            """, (rs, n) -> {
                byte[] bytes = rs.getBytes(2);
                if (bytes == null) {
                    bytes = stores.forBackend(rs.getString(4)).get(rs.getString(5))
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu paket için etiket yok."));
                }
                return new Label(rs.getString(1), bytes,
                    "etiket-" + rs.getString(3).replaceAll("[^A-Za-z0-9_-]", "") + ("PDF".equals(rs.getString(1)) ? ".pdf" : ".zpl"));
            }, orderKey, packageKey).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu paket için etiket yok."));
        audit.record(staffId, "carrier_shipment.label_download", TARGET, orderKey, Map.of("packageKey", packageKey));
        return label;
    }

    /** Carrier id of an active package, for the preview-only demo event emitter. */
    @Transactional(readOnly = true)
    public String carrierShipmentIdOf(String orderKey, String packageKey) {
        return jdbc.query("""
            select c.carrier_shipment_id from carrier_shipments c join commerce_orders o on o.id = c.order_id
            where o.order_key = ? and c.package_key = ? and c.status = 'CREATED'
            """, (rs, n) -> rs.getString(1), orderKey, packageKey).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu paket için etkin kargo kaydı yok."));
    }

    // ---- views -----------------------------------------------------------

    public record Gateway(boolean enabled, String provider, String displayName) {}

    public record EventRow(String status, String label, OffsetDateTime occurredAt, String location, String source) {}

    public record Item(
        String packageKey, String status, String trackingStatus, OffsetDateTime trackingStatusAt, int parcelCount,
        BigDecimal desi, BigDecimal weightKg, String trackingNumber, String publicTrackingUrl, boolean labelAvailable,
        String labelFormat, int attempts, boolean outcomeUnknown, String lastError, boolean canCancel, boolean canRetry,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, List<EventRow> events
    ) {}

    public record OrderView(
        String orderKey, Gateway gateway, boolean packed, boolean canRequest, List<Item> items
    ) {}

    @Transactional(readOnly = true)
    public OrderView view(String orderKey) {
        Ord order = jdbc.query("select id, status, fulfilment_status from commerce_orders where order_key = ?",
            (rs, n) -> new Ord(rs.getLong(1), rs.getString(2), rs.getString(3)), orderKey).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        boolean eligible = "PAID".equals(order.status) && List.of("UNFULFILLED", "PREPARING").contains(order.fulfilment);
        boolean packed = eligible && "PAKETLENDI".equals(jdbc.query("select status from fulfilment_tasks where order_id = ?",
            (rs, n) -> rs.getString(1), order.id).stream().findFirst().orElse(""));
        List<Item> items = jdbc.query("""
            select c.id, c.package_key, c.status, c.tracking_status, c.tracking_status_at, c.parcel_count, c.desi, c.weight_kg,
                   c.tracking_number, c.public_tracking_url, (c.label_content is not null or c.label_storage_backend = 's3') as label_available, c.label_format,
                   c.attempts, c.outcome_unknown, c.last_error, c.created_at, c.updated_at, s.status as shipment_status
            from carrier_shipments c left join commerce_shipments s on s.id = c.shipment_id
            where c.order_id = ? order by c.id
            """, (rs, n) -> {
            String status = rs.getString("status");
            String trackingStatus = rs.getString("tracking_status");
            boolean untouched = trackingStatus == null || "CREATED".equals(trackingStatus);
            boolean cancellable = switch (status) {
                case "CREATED" -> untouched && "PREPARING".equals(rs.getString("shipment_status"));
                case "CANCEL_REQUESTED", "FAILED", "DEAD", "PENDING" -> !rs.getBoolean("outcome_unknown") || "CANCEL_REQUESTED".equals(status);
                default -> false;
            };
            return new Item(rs.getString("package_key"), status, trackingStatus,
                rs.getObject("tracking_status_at", OffsetDateTime.class), rs.getInt("parcel_count"),
                rs.getBigDecimal("desi"), rs.getBigDecimal("weight_kg"), rs.getString("tracking_number"),
                rs.getString("public_tracking_url"), rs.getBoolean("label_available"), rs.getString("label_format"),
                rs.getInt("attempts"), rs.getBoolean("outcome_unknown"), rs.getString("last_error"), cancellable,
                List.of("FAILED", "DEAD").contains(status),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class),
                events(rs.getLong("id")));
        }, order.id);
        boolean defaultActive = items.stream()
            .anyMatch(i -> DEFAULT_PACKAGE.equals(i.packageKey()) && !"CANCELLED".equals(i.status()));
        return new OrderView(orderKey, new Gateway(gateway.enabled(), gateway.providerId(), gateway.displayName()),
            packed, gateway.enabled() && packed && !defaultActive, items);
    }

    private List<EventRow> events(long rowId) {
        return jdbc.query("""
            select normalized_status, occurred_at, location, source from carrier_tracking_events
            where carrier_shipment_row_id = ? order by occurred_at, id
            """, (rs, n) -> new EventRow(rs.getString(1),
            CarrierTrackingService.label(CarrierGateway.TrackingStatus.valueOf(rs.getString(1))),
            rs.getObject(2, OffsetDateTime.class), rs.getString(3), rs.getString(4)), rowId);
    }

    // ---- helpers ---------------------------------------------------------

    private record Ord(long id, String status, String fulfilment) {}

    record Row(long id, long orderId, String status, String trackingStatus, boolean outcomeUnknown, boolean dueNow,
               String carrierShipmentId, String idempotencyKey, Long shipmentId) {}

    private Ord lockOrder(String orderKey) {
        return jdbc.query("select id, status, fulfilment_status from commerce_orders where order_key = ? for update",
            (rs, n) -> new Ord(rs.getLong(1), rs.getString(2), rs.getString(3)), orderKey).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
    }

    private Row lockRow(long orderId, String packageKey) {
        return jdbc.query("""
            select id, order_id, status, tracking_status, outcome_unknown, next_attempt_at <= now(),
                   carrier_shipment_id, idempotency_key, shipment_id
            from carrier_shipments where order_id = ? and package_key = ? for update
            """, (rs, n) -> new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getBoolean(5),
            rs.getBoolean(6), rs.getString(7), rs.getString(8), rs.getObject(9, Long.class)), orderId, packageKey)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bu paket için kargo kaydı yok."));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
