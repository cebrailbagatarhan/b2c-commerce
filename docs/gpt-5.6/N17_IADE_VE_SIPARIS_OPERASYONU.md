# Sipariş ayrıntısı ve sağlayıcıdan bağımsız iade talepleri

28 Eylül 2026. Başlangıç main `107e43a7aece62ce5a69d19c86bc392ec9e21d37`. Bu teslim N17 gerçek refund/ERP kabulünü tamamlamaz. Canlı deployment açılmaz; Railway yayın tetikleyicileri duraklatılmış halde kalır.

## Uygulanan kapsam

- Yönetim sipariş listesi sipariş anahtarı/e-posta, durum ve İstanbul gün sınırlarıyla tarih aralığına göre sunucuda aranır; 25 kayıtlık sayfalama vardır. Eski `/admin/orders` endpoint'i korunur.
- `/siparisler/[orderKey]`: sipariş satırları, kayıtlı adresler, ödeme denemeleri, paketler, fatura durumu, zaman çizelgesi, iade bağlantıları, iç notlar ve üzerime al/bırak işlemleri. ADMIN/MANAGEMENT/SUPPORT erişebilir. İç notlar müşteri API'sine veya audit içeriğine girmez; audit not kimliğini tutar.
- `/hesabim/siparis/[orderKey]/iade`: müşteri kendi ödenmiş siparişinin ürün/adetlerini seçer, neden/açıklama ile talep açar, geçmişi izler ve inceleme bekleyen talebi geri çeker.
- `/iadeler` ve `/iadeler/[returnKey]`: personel durumla filtreler, talebi onaylar/reddeder ve onaylı talepteki bütün ürünlerin teslim alındığını kaydeder. Ret açıklaması zorunludur. Personelin bu ekranda yazdığı açıklama müşteriye görünür; iç not için sipariş ekranı kullanılmalıdır.

## Kurallar ve sınırlar

| Geçiş | Yetki / koşul |
|---|---|
| Yeni → SUBMITTED | Müşteri, kendisine ait PAID sipariş, geçerli kalan miktar |
| SUBMITTED → WITHDRAWN | Aynı müşteri ve güncel kayıt sürümü |
| SUBMITTED → APPROVED / REJECTED | ADMIN/MANAGEMENT/SUPPORT, güncel sürüm; rette açıklama |
| APPROVED → RECEIVED | Aynı personel rolleri; talepteki ürünlerin tamamı kontrol edilerek fiziksel kabul |

Talep miktarı pozitif ve en fazla üç ondalıklı olabilir; satın alınan miktardan SUBMITTED/APPROVED/RECEIVED talepleri çıkarılır. REJECTED/WITHDRAWN miktarı yeni talebe açar. Sipariş satırı kilidi kontrol ve yazmayı tek transaction altında tutar; eşzamanlı talepler miktarı aşamaz. UUID requestKey + normalleştirilmiş içerik özeti aynı gönderimin ikinci kayıt oluşturmasını engeller; aynı anahtarla farklı içerik 409 döner. Talep güncellemelerinde version zorunludur; eski ekranla güncelleme 409 döner.

V14 yalnız yeni tablolar/indeksler ekler, V1–V13 değişmez. Talep açma/onaylama/teslim alma siparişin PAID durumunu, ödeme kayıtlarını, ürün stoklarını veya fatura durumunu değiştirmez. RECEIVED yalnız fiziksel kabul demektir; refundStatus WAITING_PROVIDER olur. Para iadesi düğmesi kapalıdır. Müşteriye para gönderildiği söylenmez. Otomatik yasal süre kararı uygulanmaz; işletmenin ürün türü/istisna ve kabul politikası ayrıca doğrulanacaktır.

## Sonraki adımlar

1. Gerçek ödeme sağlayıcısı ve Netsis sandbox bilgileriyle refund/ERP sözleşmelerini bağla. Kargo, kupon ve KDV'nin satırlara dağıtımı ile ödenen tutardan fazla iade engelini BigDecimal/NUMERIC ile uygula.
2. Dış refund için kalıcı iş, ayrı idempotency anahtarı, timeout sorgulaması/uzlaştırma ve kontrollü retry ekle. Mevcut talep onayı doğrudan refund çağrısı olmamalı.
3. Kargo iade kodu/etiketi, parsiyel fiziksel kabul ve hasarlı/satılabilir ayrımını gerçek depo sürecine bağla. Stok geri girişi Netsis ile uzlaştırılmalı; talep sayacından türetilmemeli.
4. Fotoğraf/ek dosya, iade e-postası ve müşteri destek mesajlaşması bu teslimde yoktur. Yetkili dosya erişimi, tür/boyut denetimi ve saklama süresi ile ayrı geliştirilmelidir.
5. Tasarım/içerik editörü, genişletilmiş analiz, toplu ürün içe aktarma ve SEO işleri ayrı kalan iş paketleridir; bu sipariş/iade teslimi bunları tamamlandı saymaz.

## Kabul kanıtı

API testleri: oturum/rol/CSRF/sahiplik, paralel miktar sınırı, tekrar istek ve içerik çakışması, sürüm kontrolü, onay/ret/teslim alma, geri çekme, iç not gizliliği ve stok/ödeme değişmemesi. Browser testleri: 320/1440 px sipariş ayrıntısı, sorumlu, iç not, iade kararı/çakışma ve müşteri talep/tekrar deneme/geri çekme. Son koşu sonuçları ILERLEME.md'ye kaydedilir. Gerçek refund/kargo/Netsis çağrısı yapılmaz.
