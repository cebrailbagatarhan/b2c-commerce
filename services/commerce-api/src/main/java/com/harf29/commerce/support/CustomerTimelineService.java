package com.harf29.commerce.support;

import static com.harf29.commerce.orderops.OperationInput.bad;
import static com.harf29.commerce.orderops.OperationInput.missing;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Merged, newest-first support timeline of one customer account. Everything is selected by
 * account id; no hashes, tokens, IP/client fingerprints, notification bodies or note contents
 * are read.
 */
@Service
public class CustomerTimelineService {
    static final int MAX_PAGE_SIZE = 100;

    private static final String UNION = """
        select 'ACCOUNT_EVENT' as kind, e.created_at as at, e.id::text as ref,
               e.event_type as d1, null::text as d2, 0 as n1, 0 as n2
        from customer_access_events e
        where e.account_id = ? and e.event_type not in ('LOGIN_SUCCEEDED', 'LOGIN_FAILED')
        union all
        select 'LOGIN_SUMMARY', g.at, g.day, null::text, null::text, g.ok, g.failed
        from (
            select max(e.created_at) as at,
                   to_char((e.created_at at time zone 'Europe/Istanbul')::date, 'YYYY-MM-DD') as day,
                   (count(*) filter (where e.event_type = 'LOGIN_SUCCEEDED'))::int as ok,
                   (count(*) filter (where e.event_type = 'LOGIN_FAILED'))::int as failed
            from customer_access_events e
            where e.account_id = ? and e.event_type in ('LOGIN_SUCCEEDED', 'LOGIN_FAILED')
            group by (e.created_at at time zone 'Europe/Istanbul')::date
        ) g
        union all
        select 'ORDER_CREATED', o.created_at, o.order_key, o.status, null::text, 0, 0
        from commerce_orders o where o.account_id = ?
        union all
        select 'ORDER_PAID', o.paid_at, o.order_key, null::text, null::text, 0, 0
        from commerce_orders o where o.account_id = ? and o.paid_at is not null
        union all
        select 'ORDER_' || o.status, o.updated_at, o.order_key, null::text, null::text, 0, 0
        from commerce_orders o where o.account_id = ? and o.status in ('CANCELLED', 'EXPIRED')
        union all
        select 'SHIPMENT_SHIPPED', s.shipped_at, o.order_key, s.package_key, s.carrier_name, 0, 0
        from commerce_shipments s join commerce_orders o on o.id = s.order_id
        where o.account_id = ? and s.shipped_at is not null
        union all
        select 'SHIPMENT_DELIVERED', s.delivered_at, o.order_key, s.package_key, s.carrier_name, 0, 0
        from commerce_shipments s join commerce_orders o on o.id = s.order_id
        where o.account_id = ? and s.delivered_at is not null
        union all
        select 'RETURN_EVENT', ev.created_at, r.return_key, ev.status, o.order_key, 0, 0
        from return_request_events ev
        join return_requests r on r.id = ev.request_id
        join commerce_orders o on o.id = r.order_id
        where o.account_id = ?
        union all
        select 'NOTIFICATION', n.created_at, n.id::text, n.template_key, n.status, 0, 0
        from notification_outbox n where n.account_id = ?
        union all
        select 'STOCK_ALERT_CREATED', a.created_at, a.id::text, p.name, s.sku_code, 0, 0
        from stock_alert_subscriptions a
        join catalog_skus s on s.id = a.sku_id join catalog_products p on p.id = s.product_id
        where a.account_id = ?
        union all
        select 'STOCK_ALERT_NOTIFIED', a.notified_at, a.id::text, p.name, s.sku_code, 0, 0
        from stock_alert_subscriptions a
        join catalog_skus s on s.id = a.sku_id join catalog_products p on p.id = s.product_id
        where a.account_id = ? and a.notified_at is not null
        union all
        select 'STOCK_ALERT_CANCELLED', a.cancelled_at, a.id::text, p.name, s.sku_code, 0, 0
        from stock_alert_subscriptions a
        join catalog_skus s on s.id = a.sku_id join catalog_products p on p.id = s.product_id
        where a.account_id = ? and a.cancelled_at is not null
        union all
        select 'SUPPORT_NOTE', n.created_at, n.id::text, o.order_key,
               coalesce(st.display_name, st.email), 0, 0
        from customer_support_notes n
        left join commerce_orders o on o.id = n.order_id
        left join staff_accounts st on st.id = n.author_staff_id
        where n.account_id = ? and n.deleted_at is null
        """;
    private static final int UNION_PARAMS = 13;

    private static final Map<String, String> ACCOUNT_EVENTS = Map.ofEntries(
        Map.entry("REGISTERED", "Hesap oluşturuldu."),
        Map.entry("EMAIL_VERIFIED", "E-posta adresi doğrulandı."),
        Map.entry("PASSWORD_RESET_REQUESTED", "Parola yenileme istendi."),
        Map.entry("PASSWORD_RESET_COMPLETED", "Parola yenilendi."),
        Map.entry("PASSWORD_CHANGED", "Parola değiştirildi."),
        Map.entry("PROFILE_UPDATED", "Profil bilgileri güncellendi."),
        Map.entry("SESSION_REVOKED", "Bir oturum kapatıldı."),
        Map.entry("OTHER_SESSIONS_REVOKED", "Diğer oturumlar kapatıldı."),
        Map.entry("DATA_EXPORTED", "Kişisel veri dökümü indirildi."),
        Map.entry("ACCOUNT_DELETED", "Hesap silindi."));
    private static final Map<String, String> RETURN_STATUS = Map.of(
        "SUBMITTED", "iade talebi alındı",
        "APPROVED", "iade onaylandı",
        "REJECTED", "iade reddedildi",
        "RECEIVED", "iade ürünü teslim alındı",
        "WITHDRAWN", "iade talebi geri çekildi");
    private static final Map<String, String> ORDER_STATUS = Map.of(
        "AWAITING_PAYMENT", "ödeme bekliyor",
        "PAID", "ödendi",
        "PAYMENT_REVIEW", "ödeme inceleniyor",
        "CANCELLED", "iptal edildi",
        "EXPIRED", "süresi doldu");
    private static final Map<String, String> NOTIFICATION_STATUS = Map.of(
        "PENDING", "kuyrukta",
        "PROCESSING", "gönderiliyor",
        "RETRY", "yeniden denenecek",
        "SENT", "gönderildi",
        "DEAD", "gönderilemedi");
    private static final Map<String, String> TEMPLATES = Map.ofEntries(
        Map.entry("VERIFY_EMAIL", "E-posta doğrulama"),
        Map.entry("PASSWORD_RESET", "Parola yenileme"),
        Map.entry("PASSWORD_CHANGED", "Parola değişti"),
        Map.entry("ORDER_CREATED", "Sipariş oluşturuldu"),
        Map.entry("ORDER_PAID", "Ödeme alındı"),
        Map.entry("ORDER_PAYMENT_REVIEW", "Ödeme kontrolü"),
        Map.entry("ORDER_CANCELLED", "Sipariş iptali"),
        Map.entry("ORDER_EXPIRED", "Ödeme süresi doldu"),
        Map.entry("SHIPMENT_PREPARING", "Sipariş hazırlanıyor"),
        Map.entry("SHIPMENT_SHIPPED", "Kargoya verildi"),
        Map.entry("SHIPMENT_DELIVERED", "Teslim edildi"),
        Map.entry("STOCK_BACK_IN", "Stok haberi"),
        Map.entry("SUPPORT_MESSAGE", "Müşteri hizmetleri mesajı"));

    private final JdbcTemplate jdbc;

    public CustomerTimelineService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page timeline(long accountId, int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > MAX_PAGE_SIZE) {
            throw bad("Sayfa veya sayfa boyutu geçersiz.");
        }
        Boolean exists = jdbc.queryForObject(
            "select exists(select 1 from customer_accounts where id = ?)", Boolean.class, accountId);
        if (!Boolean.TRUE.equals(exists)) throw missing();

        Object[] args = new Object[UNION_PARAMS];
        java.util.Arrays.fill(args, accountId);
        Long total = jdbc.queryForObject("select count(*) from (" + UNION + ") t", Long.class, args);

        Object[] pageArgs = java.util.Arrays.copyOf(args, UNION_PARAMS + 2);
        pageArgs[UNION_PARAMS] = size;
        pageArgs[UNION_PARAMS + 1] = (long) page * size;
        List<Item> items = jdbc.query(
            "select * from (" + UNION + ") t order by at desc, kind, ref desc, d1 limit ? offset ?",
            (rs, n) -> item(
                rs.getString("kind"), rs.getObject("at", OffsetDateTime.class), rs.getString("ref"),
                rs.getString("d1"), rs.getString("d2"), rs.getInt("n1"), rs.getInt("n2")),
            pageArgs);
        return new Page(items, total == null ? 0 : total, page, size);
    }

    static Item item(String kind, OffsetDateTime at, String ref, String d1, String d2, int n1, int n2) {
        String group;
        String summary;
        String link = null;
        switch (kind) {
            case "ACCOUNT_EVENT" -> {
                group = "ACCOUNT";
                summary = ACCOUNT_EVENTS.getOrDefault(d1, "Hesap olayı.");
            }
            case "LOGIN_SUMMARY" -> {
                group = "ACCOUNT";
                summary = ref + " günü girişler: " + n1 + " başarılı, " + n2 + " başarısız.";
            }
            case "ORDER_CREATED" -> {
                group = "ORDER";
                summary = ref + " siparişi oluşturuldu.";
                link = "/siparisler/" + ref;
            }
            case "ORDER_PAID" -> {
                group = "ORDER";
                summary = ref + " siparişinin ödemesi alındı.";
                link = "/siparisler/" + ref;
            }
            case "ORDER_CANCELLED", "ORDER_EXPIRED" -> {
                group = "ORDER";
                summary = ref + " siparişi " + ORDER_STATUS.get(kind.substring(6)) + ".";
                link = "/siparisler/" + ref;
            }
            case "SHIPMENT_SHIPPED" -> {
                group = "SHIPMENT";
                summary = ref + " siparişi kargoya verildi (" + nullToDash(d2) + ").";
                link = "/siparisler/" + ref;
            }
            case "SHIPMENT_DELIVERED" -> {
                group = "SHIPMENT";
                summary = ref + " siparişi teslim edildi (" + nullToDash(d2) + ").";
                link = "/siparisler/" + ref;
            }
            case "RETURN_EVENT" -> {
                group = "RETURN";
                summary = ref + ": " + RETURN_STATUS.getOrDefault(d1, "iade durumu güncellendi") + ".";
                link = "/iadeler/" + ref;
            }
            case "NOTIFICATION" -> {
                group = "NOTIFICATION";
                summary = TEMPLATES.getOrDefault(d1, "Bildirim") + " e-postası "
                    + NOTIFICATION_STATUS.getOrDefault(d2, "kayıtlı") + ".";
                link = "/bildirimler";
            }
            case "STOCK_ALERT_CREATED" -> {
                group = "STOCK_ALERT";
                summary = d1 + " için stok haberi istendi.";
            }
            case "STOCK_ALERT_NOTIFIED" -> {
                group = "STOCK_ALERT";
                summary = d1 + " için stok haberi bildirimi kuyruğa alındı.";
            }
            case "STOCK_ALERT_CANCELLED" -> {
                group = "STOCK_ALERT";
                summary = d1 + " için stok haberi iptal edildi.";
            }
            case "SUPPORT_NOTE" -> {
                group = "SUPPORT_NOTE";
                summary = "Destek notu eklendi" + (d1 == null ? "" : " (sipariş " + d1 + ")")
                    + (d2 == null ? "." : " · " + d2 + ".");
                if (d1 != null) link = "/siparisler/" + d1;
            }
            default -> {
                group = "OTHER";
                summary = "Olay.";
            }
        }
        return new Item(kind, group, at, summary, link);
    }

    private static String nullToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    public record Item(String type, String group, OffsetDateTime time, String summary, String link) {}

    public record Page(List<Item> items, long total, int page, int size) {}
}
