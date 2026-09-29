# Admin

29 Harf personel operasyon arayüzü için ayrı Next.js uygulaması.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd apps/admin
npm ci
npm run typecheck
npm run build
npm run dev
```

Geliştirme adresi: http://localhost:3001

UI'deki rol kontrolleri güvenlik sınırı değildir; yetki `services/commerce-api` tarafından zorunlu tutulur. Operasyon ekranları N19 kapsamındadır.


## Sayfalar

| Adres | Bölüm | Roller |
|---|---|---|
| `/` | Özet ve yetkiye uygun kısayollar | Giriş yapmış personel; metrikler ADMIN/MANAGEMENT/SUPPORT |
| `/urunler` | Ürünler, medya ve katalog senkronizasyonu | ADMIN, MANAGEMENT, CONTENT |
| `/kampanyalar` | Kampanya ve kuponlar | ADMIN, MANAGEMENT, CONTENT |
| `/uyeler` | Üye listesi | ADMIN, MANAGEMENT, SUPPORT |
| `/uyeler/[accountId]` | Üye bilgisi, giriş ve sipariş geçmişi | ADMIN, MANAGEMENT, SUPPORT |
| `/faturalar` | Fatura hazırlığı ve entegratör durumu (gerçek faturalama kapalı) | ADMIN, MANAGEMENT |
| `/siparisler` | Siparişler | ADMIN, MANAGEMENT, SUPPORT |
| `/bildirimler` | Bildirim kuyruğu ve yeniden deneme | ADMIN, MANAGEMENT, SUPPORT |
| `/satis-tahmini` | Satış tahminleri | ADMIN, MANAGEMENT |
| `/stok-talep` | SKU talebi ve stok görünümü | ADMIN, MANAGEMENT, WAREHOUSE |

`app/(panel)/layout.tsx` ortak oturum ve menüyü korur; her route ayrı bileşen yükler. Tek sayfalık dashboard kaldırıldı. Menü bağlantıları gerçek URL'lerdir; doğrudan açma, yenileme, geri/ileri gezinme desteklenir. Masaüstünde sol menü, mobilde açılır menü kullanılır. Yetkisiz bölümün veri bileşeni mount edilmez; API yetkisi backend'de zorunlu kalır. Her sayfa yalnız ilgili veriyi yükler. Route değişiminde yeni özet, üye, sipariş, bildirim ve tahmin okuma istekleri iptal edilir; 401 yanıtı oturumu temizler ve aynı adreste giriş formuna döner. Başarısız çıkışta mevcut ekran korunur.

Doğrulama: `apps/storefront` içinden `npx playwright test --config playwright.admin.config.ts`. Testler izole yanıtlarla route ayrımı, rol menüleri, doğrudan URL/giriş, üye detayı, geri/ileri, bildirim yeniden deneme, 401 ve mobil görünümü kontrol eder; gerçek personel/production işlemi değildir.

28 Eylül 2026: PR #34 kullanıcı talimatıyla main'e alındı; canlı deployment kapalı kalır. Yayın tetikleyicileri N21 runbook'unda belgelenmiştir.


## Analiz verilerini dışa aktarma

Özet (`/`), satış tahmini (`/satis-tahmini`) ve stok/talep (`/stok-talep`) sayfalarında **CSV indir**, **Excel indir** veya **PDF indir** düğmesini kullanın. Dosya, sayfaya yüklenen ve personelin okumaya yetkili olduğu verinin anlık kopyasıdır; indirme sırasında veri yeniden sorgulanmaz. Güncel veri için sayfayı yenileyin. Dosya adı rapor türünü ve UTC indirme zamanını içerir.

- Özet: üye/giriş sayıları, 7 ve 30 günlük ödenmiş sipariş sayıları ve TRY tutarları.
- Satış tahmini: gerçek tutarlar, tahminler, örnek gün/sipariş sayısı, yöntem, veri kalitesi ve açıklama.
- Stok/talep: **ekranda yüklenen en fazla 200 SKU**, adetler, stok, tahminler, günlük talep, stok kapsama süresi, risk ve veri kalitesi. Tüm kataloğun veya geçmiş siparişlerin dışa aktarımı değildir. Boş sonuçta yalnız sütun başlıkları indirilir.

CSV seçeneği Excel uyumlu metin dosyasıdır. UTF-8 BOM Türkçe karakterleri, noktalı virgül sütunları, virgül ondalıkları ayırır. Excel farklı bölgesel ayarda tek sütun gösterirse Veri → Metinden/CSV ile UTF-8 ve noktalı virgül seçin. SKU gibi kodların baştaki sıfırlarını korumak için bu sütunu içe aktarırken **Metin** seçin. Metin hücrelerinde formül başlangıçlarına koruyucu apostrof eklenir; tırnaklar ve çok satırlı değerler CSV kurallarına göre kaçırılır.

Hesaplanamayan tahminler boş, gerçek sıfırlar 0 olarak aktarılır. Risk/veri kalitesi alanlarında backend kodları (HIGH, MEDIUM, LOW, UNKNOWN, INSUFFICIENT) korunur. Tutarlar ödenmiş sipariş toplamlarıdır; net kâr veya iadeler düşülmüş gelir hesabı değildir. Yeni API yetkisi, DB migration veya dış servis gerekmez.


### Excel (.xlsx) ve PDF

**Excel indir** gerçek XLSX dosyası oluşturur. SKU dahil metinler metin hücresi, tutar ve adetler sayısal hücre, hesaplanamayan tahminler boş hücre olarak saklanır. Başında `=`, `+`, `-` veya `@` olan metinler formüle dönüşmez. Rapor tek çalışma sayfasında başlık/kapsam/İstanbul saatli indirme zamanı, filtre, dondurulmuş sütun başlıkları ve marka renklerini içerir. CSV'nin aksine SKU baştaki sıfırları XLSX'te otomatik korunur.

**PDF indir** fontları gömülü, Türkçe karakterli gerçek PDF oluşturur; yazdır penceresine bağımlı değildir. Özet ve satış tahmini dikey gösterge/değer düzeninde, stok/talep yatay A4 tabloda sunulur. Çok sayfalı tablolarda başlık ve sayfa numaraları tekrarlanır. Boş rapor açıkça belirtilir; hesaplanamayan tahminlerin değeri boş kalır.

Üç format aynı API verisi ve aynı yetki sınırlarını kullanır; stok/talep **en fazla 200 SKU** içerir. Kütüphaneler XLSX/PDF düğmesine basıldığında yüklenir. Paket içindeki Roboto fontları kullanılır; dış rapor servisi/CDN yoktur. Hazırlanırken tekrar tıklama engellenir, hata durumunda yeniden denenebilir. Rapor tamamlanmadan sayfadan çıkılır veya oturum kapatılırsa indirme yapılmaz.

Fatura hazırlığının kapsamı ve gerçek sağlayıcı bağlantısı için kalan işler: [N15_FATURA_HAZIRLIGI.md](../../docs/gpt-5.6/N15_FATURA_HAZIRLIGI.md).


Siparişler artık sunucuda filtrelenip 25 kayıtlık sayfalarla listelenir. `/siparisler/[orderKey]` ayrıntı/iç not/sorumlu yönetimi; `/iadeler` ve `/iadeler/[returnKey]` iade talepleri için ADMIN/MANAGEMENT/SUPPORT kullanılır. Gerçek para iadesi kapalıdır. [Kapsam ve kalan işler](../../docs/gpt-5.6/N17_IADE_VE_SIPARIS_OPERASYONU.md).
