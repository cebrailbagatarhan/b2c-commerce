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

## İade faturası ve iptal belgesi — iç kısım (18 Ekim 2026, V51)

Gerçek sağlayıcı olmadan yapılabilen kısım tamamlandı; `InvoiceGateway.cancel` ve `issueReturn` artık yer tutucu değildir (port aynı kaldı, `cancel` da sağlayıcının oluşturduğu iptal belgesini `IssueResult` olarak döndürür). Gerçek e-fatura/e-arşiv iade/iptal senaryosu, GİB şeması, seri/önek ve kimlik bilgisi hâlâ dış bağımlılıktır (DIS_BAGIMLILIK).

**Veri modeli.** İade ve iptal belgeleri `invoice_documents` tablosunun yeni türleridir (`kind` = `RETURN` | `CANCEL`; V35'te yalnız `SALE`/`RETURN` vardı). Böylece durum makinesi, kilit süresi, geri çekilme, dosya saklama (PDF/XML) ve sistem durumu kartı değişmeden çalışır. V51 yalnız ekleme yapar; mevcut SALE satırlarına dokunmaz. Yeni sütunlar: `document_key` (müşteri/panel uç noktalarının kullandığı opak anahtar), `original_document_id` (düzeltilen satış belgesi), `refund_id`, `reason`, `snapshot` (satırlar, KDV, toplamlar; tutarlar metin olarak saklanır). Bir tetikleyici belgenin türünü, siparişini, iade/orijinal bağını, idempotency anahtarını ve snapshot'ını sonradan değiştirmeyi engeller; durum sütunları değişir. Kısmi tekil indeksler: iade başına en fazla bir RETURN, siparişe en fazla bir CANCEL.

| Belge | Kaynak | Idempotency anahtarı | Ne zaman oluşur |
|---|---|---|---|
| İade faturası (RETURN) | `SUCCEEDED` durumdaki `payment_refunds` (tür RETURN) | `b2c-inv-ret:<refundKey>` | Satış faturası `ISSUED`, siparişin iptal belgesi yok |
| İptal belgesi (CANCEL) | İptal edilmiş sipariş (`status` veya `fulfilment_status` = `CANCELLED`) | `b2c-inv-cnl:<orderKey>` | Satış faturası `ISSUED`, siparişte iade faturası yok |

- **Tutarlar iadenin kendisinden gelir.** İstekte tutar, satır veya KDV alanı yoktur. RETURN snapshot'ı iadenin `payment_refund_lines` satırlarından (iade edilen adet ve ödenen tutar, yani indirim payı düşülmüş) ve siparişin dondurulmuş satır snapshot'ından (SKU, ad, KDV oranı, net/KDV/brüt) oluşturulur; iade kargosu varsa siparişin kargo net/KDV'si (sipariş toplamları eksi satır toplamları) kullanılır. Satır toplamı iade ve toplam tutarla uyuşmazsa belge oluşmaz (409). Kısmi iadede satır net tutarı, kümülatif orantılı payların farkıdır; bir satırın tamamı iade edilince faturalanan net ve KDV tam olarak kredi edilir, kuruş kaybolmaz veya eklenmez (daha düşük numaralı bir iade sonradan başarılı olursa tek kuruşluk fark olabilir). Kargo KDV oranı siparişte saklanmadığı için ayrılan tutarlardan türetilir ve en yakın tam yüzdeye yuvarlanır. Katalog fiyatı, ürün adı veya adres sonradan değişse de belge değişmez.
- **İyi niyet iadesi (GOODWILL)** satır dağılımı taşımadığından iade faturası almaz (409). Bu bir iş kararı bekler: işletme bu tür iadeler için hangi belgeyi kesmek istediğini söylemelidir.
- **İptal belgesi** siparişin tüm satır, KDV ve toplam snapshot'ını saklar ve sağlayıcıda `cancel(originalProviderDocumentId, "Sipariş iptali", key)` ile satış faturasını iptal eder; ISSUED olunca satış belgesinin durumu `CANCELLED` olur (V35'ten beri tanımlı durum). İptal belgesi ile iade faturası birbirini dışlar (aynı siparişte ikisi birden olmaz); kontrol siparişe özel advisory kilidi altında yapılır.
- **Dayanıklı iş ve sağlayıcı sonuçları satış faturasıyla aynıdır.** `InvoiceWorker` her türü işler. Zaman aşımında yeniden göndermeden önce `queryByIdempotencyKey` çağrılır; sorgu da başarısızsa sonuç "belirsiz" kalır ve sonraki tur önce sorgular. Sağlayıcı reddi (`REJECTED`) otomatik tekrarlanmaz; yetkili kişi "Yeniden dene" der. Deneme hakkı bitince `DEAD` olur.
- **Demo sağlayıcı yalnız önizlemede** çalışır (`INVOICE_PROVIDER=fake`, `ACCOUNT_PREVIEW_MODE=true`, üretim profili yok): `DEMO…` numaralı, "ÖRNEK — GEÇERSİZ BELGE" damgalı PDF/XML üretir; iade belgeleri `Ref:` ile satış belgesine atıf yapar ve yalnız demo sağlayıcının kendi kestiği satış belgesine bağlanabilir. `INVOICE_PROVIDER=disabled` iken hiçbir şey üretilmez: manuel düzenleme/yeniden deneme 409, kuyruktakiler "Fatura sağlayıcısı yapılandırılmadı" notuyla bekler ve deneme hakkı yakılmaz, müşteri indirme görmez.
- **Otomatik kuyruğa alma** `INVOICE_CREDIT_AUTO_ISSUE` ile (varsayılan **kapalı**) yalnız iade faturası içindir: iade `SUCCEEDED` olduğu işlemde, satış faturası zaten düzenlenmişse kuyruğa alınır; uygun değilse sessizce atlanır, iadeyi asla bozmaz. İptal belgesi hiçbir zaman otomatik oluşmaz.

**Yönetim paneli (`/faturalar`).** Satış tablosunun altında "İade faturaları ve iptal belgeleri" tablosu: başarılı iade ödemeleri ve faturası düzenlenmiş iptal edilmiş siparişler belgesiyle ya da "düzenle" düğmesiyle listelenir; neden engellendiği yazılır. Roller satış faturasıyla aynıdır: liste, düzenleme ve yeniden deneme ADMIN/MANAGEMENT; PDF/XML indirme ADMIN/MANAGEMENT/SUPPORT. Denetim kayıtları: `INVOICE_CREDIT_ISSUE_REQUESTED`, `INVOICE_CREDIT_RETRY`, `INVOICE_CREDIT_ISSUED`, `INVOICE_CREDIT_DOCUMENT_DOWNLOADED` (belge numarası, tür, biçim; kişisel veri yok). Liste kişisel veri, adres veya vergi numarası içermez.

**Müşteri.** Sipariş ayrıntısında yalnız kendi `creditDocuments` listesi (tür, tutar, hazırlanıyor/düzenlendi, indirme); iç anahtar, belge numarası veya hata gösterilmez. PDF indirme `GET /api/v1/account/orders/{orderKey}/credit-documents/{documentKey}/document`; başkasının belgesi, başka siparişin anahtarı ve olmayan belge aynı 404'tür, sağlayıcı kapalıyken 404. İptal belgesiyle iptal edilen faturada müşteriye "fatura iptal edildi" gösterilir.

**Bilinen sınırlar.** (1) Düzenlenmiş faturası olan **ödenmiş bir siparişi iptal eden bir akış kodda yoktur** (`CANCELLED` yalnız ödenmemiş siparişlerde ayarlanır); iptal belgesi bu akış eklenince veya `fulfilment_status = CANCELLED` ayarlandığında kullanılabilir, testlerde durum doğrudan ayarlanır. (2) Satış faturası düzenlenmeden başarılı olan iadeler için belge oluşmaz; fatura sonradan düzenlenince personel "İade faturası düzenle" der (otomatik telafi yok). (3) İyi niyet iadesi yukarıda. (4) Gerçek sağlayıcı sözleşmesi, e-fatura iade/iptal kuralları (e-fatura iptal edilemez, iade faturası gerekir; e-arşivde iptal farklıdır), muhasebe/KDV beyanı etkisi ve Netsis eşlemesi işletmeyle doğrulanmadan canlıya alınmaz.

## Veritabanı ve geriye uyumluluk

V13, checkout_drafts ve commerce_orders tablolarına nullable JSONB snapshot alanı, invoice_preparations tablosu ve ödenmiş sipariş listesi için kısmi indeks ekler. Eski siparişleri bireysel/kurumsal varsayarak doldurmaz; NULL korunur. Yeni hazırlık kaydı eski veriyi değiştirmez. Migration test ortamında Flyway ile doğrulanır; gerçek staging yedeği/restore/migration provası canlıya geçişte hâlâ gereklidir. Production DB'ye uygulanmadı. Mevcut V1–V12 dosyaları değiştirilmez.

## Sonraki uygulayıcıya kalan işler

- Şirketin gerçek Netsis sürümü, mevcut e-belge sağlayıcısı, faturalamanın ERP mi entegratör mü tarafından yönetileceği, sandbox ve yetkili API sözleşmesi alınmalı. Secret'lar repoya yazılmamalı.
- Mükellef sorgusu, e-fatura/e-arşiv seçimi, belge senaryosu, imzalama/gönderim ve saklama gerçek sözleşmeye bağlanmalı. Fatura kesme zamanı, kargo/indirim/KDV eşlemesi işletmeyle doğrulanmalı.
- Hazırlık tablosunu kullanan kalıcı provider işi, dış idempotency anahtarı, timeout sonrası belge sorgulama/uzlaştırma, kontrollü retry ve hata sınıfları eklenmeli. İki kez belge üretme önlenmeli.
- Eski siparişlerin eksik bilgileri için yetkili ve denetim kayıtlı düzeltme süreci tasarlanmalı; mevcut müşteri profilinden sessizce geçmiş bilgi türetilmemeli.
- Belge numarası/ETTN, sağlayıcı durumları ve müşteri bildirimi gerçek sağlayıcıyla tamamlanmalı. İptal/iade belgesinin iç kısmı (V51, yukarıda) hazırdır; gerçek sağlayıcıyla senaryo, şema ve KDV beyanı eşlemesi kalır.
- Sandbox'ta başarılı belge, reddedilen belge, ağ zaman aşımı, duplicate istek, durum güncellemesi, müşteri sahipliği ve iptal/iade kabul testleri geçmeden canlı faturalama açılmamalı. İç kısım için bu senaryoların demo sağlayıcıyla karşılığı `InvoiceCreditDocumentIntegrationTests` içindedir; sandbox kanıtı yerine geçmez.

## Doğrulama

API/DB: fatura alanı doğrulama, immutable snapshot, ödeme sonrası hazırlık, paralel ve tekrar istek, eski kayıt, rol/CSRF, müşteri sahipliği ve taslak süresi dolması. UI: mobil/masaüstü bireysel-kurumsal form, zorunlu alanlar, tip değişince alan temizliği, yönetim filtresi/hata tekrar denemesi ve kapalı fatura kesme. DB → API → storefront testi kurumsal formu doldurur ve sunucuda saklanan bilgiyi okur. İade/iptal belgesi: iade başına tek belge (tekrar ve eşzamanlı tetikleme), iade kaydından alınan satır ve KDV snapshot'ı, bölünmüş iadelerde net/KDV toplamı, zaman aşımı → sorgu, ret otomatik tekrarlanmaz, roller, sahiplik, iptal/iade dışlaması, otomatik bayrak kapalı/açık, `disabled` sağlayıcı ve veritabanı kısıtları; panel Playwright 320/1440 px. Son koşu sonuçları ILERLEME.md içindedir.
