package com.harf29.commerce.notification;

import com.harf29.commerce.account.AccountMailProperties;
import com.harf29.commerce.brand.BrandProperties;
import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class NotificationTemplateService {
    private final ObjectMapper json;
    private final AccountMailProperties mail;
    private final BrandProperties brand;

    public NotificationTemplateService(ObjectMapper json, AccountMailProperties mail, BrandProperties brand) {
        this.json = json;
        this.mail = mail;
        this.brand = brand;
    }

    public RenderedNotification render(OutboxItem item) {
        Map<String, Object> payload = json.readValue(
            item.payloadJson(),
            new TypeReference<Map<String, Object>>() {}
        );

        String store = brand.getBrandName();

        return switch (item.templateKey()) {
            case "VERIFY_EMAIL" -> new RenderedNotification(
                store + " e-posta doğrulama",
                store + " hesabını doğrulamak için bağlantıyı aç:\n\n"
                    + link("/hesap/dogrula", string(payload, "token"))
                    + "\n\nBu bağlantı süreli ve tek kullanımlıktır."
            );
            case "PASSWORD_RESET" -> new RenderedNotification(
                store + " parola yenileme",
                "Parolanı yenilemek için bağlantıyı aç:\n\n"
                    + link("/hesap/parola-yenile", string(payload, "token"))
                    + "\n\nBu isteği sen yapmadıysan e-postayı yok sayabilirsin."
            );
            case "ACCOUNT_EXISTS" -> new RenderedNotification(
                store + " hesabın zaten var",
                "Bu e-posta adresiyle yeni bir kayıt denendi, ancak bu adresle zaten bir " + store + " hesabın var.\n\n"
                    + "Giriş yapabilirsin. Parolanı hatırlamıyorsan yenilemek için bağlantıyı aç:\n\n"
                    + link("/hesap/parola-yenile", string(payload, "token"))
                    + "\n\nBu bağlantı süreli ve tek kullanımlıktır. Kaydı sen denemediysen bu e-postayı yok sayabilirsin; "
                    + "hesabında hiçbir şey değişmedi."
            );
            case "PASSWORD_CHANGED" -> new RenderedNotification(
                store + " parolan değiştirildi",
                "Hesabının parolası az önce değiştirildi ve diğer cihazlardaki oturumların kapatıldı.\n\n"
                    + "Bu değişikliği sen yapmadıysan hemen parolanı yenile ve bizimle iletişime geç."
            );
            case "EMAIL_CHANGE_CONFIRM" -> new RenderedNotification(
                store + " yeni e-posta adresini doğrula",
                store + " hesabının e-posta adresini bu adresle değiştirmek için bağlantıyı aç:\n\n"
                    + link("/hesap/eposta-dogrula", string(payload, "token"))
                    + "\n\nBu bağlantı süreli ve tek kullanımlıktır. Bu isteği sen yapmadıysan e-postayı yok sayabilirsin."
            );
            case "EMAIL_CHANGE_NOTICE" -> new RenderedNotification(
                store + " e-posta değişikliği istendi",
                "Hesabının e-posta adresinin " + string(payload, "newEmailMasked")
                    + " olarak değiştirilmesi istendi.\n\n"
                    + "Bu isteği sen yaptıysan bir şey yapman gerekmez; yeni adrese gönderilen bağlantıyla onaylayabilirsin.\n"
                    + "Sen yapmadıysan değişikliği iptal et:\n\n"
                    + link("/hesap/eposta-iptal", string(payload, "token"))
                    + "\n\nİptal ettikten sonra parolanı da değiştirmeni öneririz."
            );
            case "EMAIL_CHANGED" -> new RenderedNotification(
                store + " e-posta adresin değiştirildi",
                "Hesabının e-posta adresi " + string(payload, "newEmailMasked") + " olarak değiştirildi ve diğer cihazlardaki oturumların kapatıldı.\n\n"
                    + undoParagraph(payload)
            );
            case "EMAIL_CHANGE_UNDONE" -> new RenderedNotification(
                store + " e-posta değişikliği geri alındı",
                "Hesabının e-posta adresi bu adrese geri döndürüldü ve tüm cihazlardaki oturumların kapatıldı.\n\n"
                    + "Değişikliği sen yapmadıysan hesabına başkası erişmiş olabilir. Eski parolan güvenlik için geçersiz kılındı; "
                    + "yeni bir parola belirleyene kadar hesabına giriş yapılamaz:\n\n"
                    + link("/hesap/parola-yenile", string(payload, "token"))
                    + "\n\nBu bağlantı süreli ve tek kullanımlıktır. Süresi dolarsa giriş ekranındaki "
                    + "\"Parolamı unuttum\" bağlantısıyla yeni bağlantı isteyebilirsin."
            );
            case "ORDER_CREATED" -> order(
                payload,
                "Siparişin oluşturuldu",
                "Siparişin oluşturuldu ve ödeme bekleniyor."
            );
            case "ORDER_PAID" -> order(
                payload,
                "Ödemen alındı",
                "Ödemen doğrulandı. Siparişin hazırlanma sürecine geçebilir."
            );
            case "ORDER_PAYMENT_REVIEW" -> order(
                payload,
                "Ödemen kontrol ediliyor",
                "Ödemen alındı ancak stok rezervasyon süresi dolduğu için siparişin operasyon kontrolüne alındı."
            );
            case "ORDER_CANCELLED" -> order(
                payload,
                "Sipariş iptal edildi",
                "Siparişin iptal edildi."
            );
            case "ORDER_EXPIRED" -> order(
                payload,
                "Sipariş ödeme süresi doldu",
                "Ödeme süresi dolduğu için stok rezervasyonu serbest bırakıldı."
            );
            case "SHIPMENT_PREPARING" -> order(
                payload,
                "Siparişin hazırlanıyor",
                "Siparişindeki paket hazırlanıyor."
            );
            case "SHIPMENT_SHIPPED" -> order(
                payload,
                "Siparişin kargoya verildi",
                shipmentText(payload, "Paket taşıyıcıya teslim edildi.")
            );
            case "SHIPMENT_DELIVERED" -> order(
                payload,
                "Siparişin teslim edildi",
                "Paket teslim edildi."
            );
            case "STOCK_BACK_IN" -> new RenderedNotification(
                "Aradığın ürün tekrar stokta · " + string(payload, "productName"),
                string(payload, "productName") + " tekrar stokta.\n\n"
                    + plainLink("/urun/" + URLEncoder.encode(
                        string(payload, "productSlug"), StandardCharsets.UTF_8))
                    + "\n\nStoklar sınırlı olabilir. Bu bildirim yalnızca bir kez gönderilir; "
                    + "hesabındaki \"Stok habercilerim\" bölümünden yeni haber isteyebilirsin."
            );
            case "PRICE_DROP" -> new RenderedNotification(
                "Fiyatı düştü · " + string(payload, "productName"),
                string(payload, "productName") + " için fiyat düştü.\n\n"
                    + "Yeni fiyat: " + tryAmount(string(payload, "newPrice"))
                    + "\nAlarm kurduğundaki fiyat: " + tryAmount(string(payload, "previousPrice"))
                    + "\n\n" + plainLink("/urun/" + URLEncoder.encode(
                        string(payload, "productSlug"), StandardCharsets.UTF_8))
                    + "\n\nFiyat ve stok her an değişebilir; güncel tutar ürün sayfasında ve sepetinde gösterilir. "
                    + "Bu bildirim yalnızca bir kez gönderilir; hesabındaki \"Fiyat alarmlarım\" bölümünden yeni alarm kurabilirsin."
            );
            case "SUPPORT_MESSAGE" -> new RenderedNotification(
                store + " müşteri hizmetleri",
                string(payload, "message")
            );
            default -> throw new IllegalArgumentException(
                "Bilinmeyen bildirim şablonu: " + item.templateKey()
            );
        };
    }

    private RenderedNotification order(
        Map<String, Object> payload,
        String subject,
        String message
    ) {
        String orderKey = string(payload, "orderKey");
        return new RenderedNotification(
            subject + " · " + orderKey,
            message + "\n\nSipariş: " + orderKey
        );
    }

    private String shipmentText(Map<String, Object> payload, String prefix) {
        Object tracking = payload.get("trackingNumber");
        if (tracking == null || tracking.toString().isBlank()) return prefix;
        return prefix + "\nTakip numarası: " + tracking;
    }

    private String plainLink(String path) {
        if (!mail.getStorefrontBaseUrl().startsWith("https://")) {
            throw new IllegalStateException("Storefront base URL yapılandırılmadı.");
        }
        return mail.getStorefrontBaseUrl().replaceAll("/+$", "") + path;
    }

    private String link(String path, String token) {
        if (!mail.getStorefrontBaseUrl().startsWith("https://")) {
            throw new IllegalStateException("Storefront base URL yapılandırılmadı.");
        }
        String base = mail.getStorefrontBaseUrl().replaceAll("/+$", "");
        return base + path + "?token="
            + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    /** Text for the old address after a confirmed change; the undo link exists only while the window is open. */
    private String undoParagraph(Map<String, Object> payload) {
        Object token = payload.get("undoToken");
        if (token == null || token.toString().isBlank()) {
            return "Bu değişikliği sen yapmadıysan hemen bizimle iletişime geç.";
        }
        String hours = payload.get("undoHours") == null ? "" : payload.get("undoHours").toString();
        return "Bu değişikliği sen yapmadıysan " + (hours.isBlank() ? "kısa süre" : hours + " saat") + " içinde geri alabilirsin:\n\n"
            + link("/hesap/eposta-geri-al", token.toString())
            + "\n\nBağlantı tek kullanımlıktır. Geri alırsan eski adresin geri döner, tüm oturumlar kapanır ve parolanı yenilemen için bir bağlantı göndeririz.";
    }

    private String tryAmount(String plain) {
        java.text.DecimalFormat format = new java.text.DecimalFormat("#,##0.00",
            java.text.DecimalFormatSymbols.getInstance(java.util.Locale.forLanguageTag("tr-TR")));
        return format.format(new java.math.BigDecimal(plain)) + " TL";
    }

    private String string(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("Bildirim payload alanı eksik: " + key);
        }
        return value.toString();
    }

    public record RenderedNotification(String subject, String text) {}
}
