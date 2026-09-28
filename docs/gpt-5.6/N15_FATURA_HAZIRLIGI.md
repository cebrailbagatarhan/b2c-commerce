# E-fatura / e-arşiv hazırlığı — sağlayıcı bağlantısı bekleniyor

28 Eylül 2026 kullanıcı talebi: sağlayıcı bilgisi olmadan yapılabilecek kısmı tamamla, gerçek bağlantı sonraya kalsın. Çalışma PR #34 üzerindedir. Kullanıcının son talimatı tamamlanan işleri main'e almaktır; canlı yayın kapalı kalır. N15 gerçek ERP/fatura entegrasyonu tamamlanmış sayılmaz.

## Uygulanan akış

1. Checkout adres adımında bireysel/kurumsal fatura türü seçilir. Kurumsal türde ticari unvan, vergi dairesi ve 10/11 rakamlı vergi/T.C. kimlik numarası girilir. Bireyselde TCKN isteğe bağlıdır; alıcı adı fatura adresinden gelir.
2. Backend uzunluk, tür, zorunlu alan, rakam biçimi ve kontrol karakterlerini doğrular. Bu resmi mükellef/kimlik doğrulaması veya e-fatura uygunluk kararı değildir. Gerçek entegratörün doğrulama sözleşmesi ayrıca uygulanacaktır.
3. Bilgiler yalnız ilgili checkout taslağında tutulur. Genel müşteri profilini genişleten veya cari hesap açan bir modül yoktur. Eski istemci billingProfile göndermediğinde mevcut taslak bilgisi korunur; ilk kullanım bireyseldir. Tür bireysele açıkça çevrilince kurumsal alanlar temizlenir.
4. Adres/fatura bilgisi değiştirilince mevcut checkout akışı teslimat ve koşul onayını sıfırlar. Süresi dolan taslakta fatura bilgisi temizlenir.
5. Sipariş hazırlanırken fatura bilgisi mevcut adres, ürün, KDV ve tutar snapshot'larıyla birlikte siparişte sabitlenir. Sonraki taslak değişikliği geçmiş siparişi değiştirmez.
6. Başarılı ve zamanında ödeme, aynı DB transaction içinde bir yerel invoice_preparations kaydı açar. Ödeme bekleyen veya PAYMENT_REVIEW durumunda hazırlık açılmaz. Tekil order_id + sipariş satır kilidi paralel/tekrar istekte ikinci kayıt oluşmasını engeller. Audit yalnız sipariş anahtarı ve durum taşır; vergi/kimlik numarası yazmaz.
7. `/faturalar`: ADMIN/MANAGEMENT son 200 ödenmiş siparişi görür, görüntülenen listeyi duruma göre filtreler ve eksik yerel hazırlık kaydını oluşturur. Rol backend'de zorunludur; POST CSRF korumalıdır. Liste ham vergi/kimlik numarası veya adres içermez.
8. Müşterinin kendi sipariş ayrıntısında fatura durumu görünür; başka müşterinin siparişine erişim mevcut sahiplik kontrolüyle engellenir.

## Durumlar

| Durum | Anlam |
|---|---|
| NOT_APPLICABLE | Sipariş ödenmiş durumda değil; indirilebilir fatura yok |
| NOT_PREPARED | Ödenmiş ve bilgi snapshot'ı var, yerel hazırlık kaydı henüz yok |
| NEEDS_INFORMATION | Eski siparişte doğrulanmış fatura türü/bilgisi snapshot'ı yok; operasyon incelemesi gerekir |
| WAITING_PROVIDER | Yerel hazırlık var; gerçek entegratör bağlantısı bekleniyor |

`providerConfigured`, `issuanceEnabled` ve `documentAvailable` şu teslimde daima false. Fatura kes düğmesi kapalıdır. Fatura numarası, ETTN, gönderildi/başarılı durumu veya sahte PDF üretilmez. Analiz PDF'leri fatura yerine kullanılmaz. Dış sisteme çağrı ve fatura e-postası yoktur.

## Veritabanı ve geriye uyumluluk

V13, checkout_drafts ve commerce_orders tablolarına nullable JSONB snapshot alanı, invoice_preparations tablosu ve ödenmiş sipariş listesi için kısmi indeks ekler. Eski siparişleri bireysel/kurumsal varsayarak doldurmaz; NULL korunur. Yeni hazırlık kaydı eski veriyi değiştirmez. Migration test ortamında Flyway ile doğrulanır; gerçek staging yedeği/restore/migration provası canlıya geçişte hâlâ gereklidir. Production DB'ye uygulanmadı. Mevcut V1–V12 dosyaları değiştirilmez.

## Sonraki uygulayıcıya kalan işler

- Şirketin gerçek Netsis sürümü, mevcut e-belge sağlayıcısı, faturalamanın ERP mi entegratör mü tarafından yönetileceği, sandbox ve yetkili API sözleşmesi alınmalı. Secret'lar repoya yazılmamalı.
- Mükellef sorgusu, e-fatura/e-arşiv seçimi, belge senaryosu, imzalama/gönderim ve saklama gerçek sözleşmeye bağlanmalı. Fatura kesme zamanı, kargo/indirim/KDV eşlemesi işletmeyle doğrulanmalı.
- Hazırlık tablosunu kullanan kalıcı provider işi, dış idempotency anahtarı, timeout sonrası belge sorgulama/uzlaştırma, kontrollü retry ve hata sınıfları eklenmeli. İki kez belge üretme önlenmeli.
- Eski siparişlerin eksik bilgileri için yetkili ve denetim kayıtlı düzeltme süreci tasarlanmalı; mevcut müşteri profilinden sessizce geçmiş bilgi türetilmemeli.
- Belge numarası/ETTN, sağlayıcı durumları, güvenli PDF/XML saklama/indirme, müşteri bildirimi ve iptal/iade belge akışı gerçek sağlayıcıyla tamamlanmalı.
- Sandbox'ta başarılı belge, reddedilen belge, ağ zaman aşımı, duplicate istek, durum güncellemesi, müşteri sahipliği ve iptal/iade kabul testleri geçmeden canlı faturalama açılmamalı.

## Doğrulama

API/DB: fatura alanı doğrulama, immutable snapshot, ödeme sonrası hazırlık, paralel ve tekrar istek, eski kayıt, rol/CSRF, müşteri sahipliği ve taslak süresi dolması. UI: mobil/masaüstü bireysel-kurumsal form, zorunlu alanlar, tip değişince alan temizliği, yönetim filtresi/hata tekrar denemesi ve kapalı fatura kesme. DB → API → storefront testi kurumsal formu doldurur ve sunucuda saklanan bilgiyi okur. Son koşu sonuçları ILERLEME.md içindedir.
