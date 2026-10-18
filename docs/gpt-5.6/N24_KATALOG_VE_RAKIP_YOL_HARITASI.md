# N24 — Ürün kodları, katalog operasyonu ve rakip karşılaştırması

İnceleme: 28 Eylül 2026. Hedef tek satıcılı 29 Harf AVM. Çok satıcılı pazaryeri, cari hesap ve bayi işleyişi eklenmez. Başlangıç main: `f956cdeae88ccefafa04ca871aec12484bd9979e` (PR #35 sonrası). Bu belge mevcut kod incelemesi ve halka açık birincil kaynaklara dayanır; rakiplerin özel paneline veya iç mimarisine erişim iddiası yoktur. Canlı yayın kapalı kalır.

## 1. İncelenen örnekler ve alınan kararlar

| Kaynak | Doğrulanan örnek | 29 Harf için sonuç |
|---|---|---|
| [Trendyol ürün/alışveriş](https://www.trendyol.com/yardim/urun-ve-alisveris), [iade](https://www.trendyol.com/s/trendyol-iade) | Kategori keşfi, favoriler, sipariş/iade takibi | Mevcut hesap/favori/iade temeli korunur. Gerçek kargo ve geri ödeme kabulü görsel özelliklerden önce gelir. |
| [Hepsiburada](https://www.hepsiburada.com/) | Ürün/kategori/marka araması, ürün puanları ve kampanyalar; fiyat/özellik karşılaştırması açıklamaları | N25: aynı kategoride 2–4 ürün, varyant, gerçek özellik/fiyat/stok ve yalnız farklar ekranı eklendi. Özellik verisi kalitesi geliştirilmeli; yapay yorum veya puan eklenmez. |
| [A101](https://www.a101.com.tr/) | Tarihli güncel/gelecek hafta afişleri, kampanya/kategori koleksiyonları | N25: kampanya motoruna bağlı tarihli koleksiyon ve Yakında sayfaları eklendi. Özel afiş yükleme sonraki iştir; A101 operasyonunun aynısı veya anlık teslimat taahhüdü yapılmaz. |
| [ikas ürünler](https://support.ikas.com/tr/urunler) | Birleşik filtreler, görselsiz ürün filtresi, toplu düzenleme ve filtreli dışa aktarma | Bu teslimde sunucu araması, kalite filtreleri ve filtreli CSV/XLSX eklendi. Toplu yazma ayrı, önizlemeli iş olmalı. |
| [ikas barkod etiketi](https://support.ikas.com/tr/tr/urun-barkod-etiketi) | Etikette barkod, ürün/varyant adı, SKU ve fiyat seçenekleri | Sonraki iş gerçek barkod kodlayıcılı, yazıcı ölçülü etiket üretimi; salt kod metni gösterme baskı desteği sayılmaz. |
| [Shopify SKU](https://help.shopify.com/en/manual/products/details/sku) | SKU'nun ürün/varyant takibindeki rolü | SKU ile barkod ayrı kalır; SKU üreticinin GTIN'i gibi sunulmaz, baştaki sıfırlar kaybolmaz. |

Karşılaştırma özellik seçimidir; bu şirketlerin trafik kapasitesine, lojistiğine veya operasyon olgunluğuna erişildiğinin kanıtı değildir. Marka, logo ve fotoğrafları kopyalanmaz.

## 2. Kodda bulunan durum ve bu teslim

| Alan | Önceki durum / sorun | Bu teslim |
|---|---|---|
| Manuel ürün ekleme | SKU ve barkod formu zaten vardı | Form yeniden kurulmadı; 96 karakter sınırı ve kod açıklamaları eklendi. |
| Barkod doğrulama | Backend uzunluğu doğrulamıyordu; DB hatası oluşabiliyordu | Oluşturma/güncellemede en fazla 96 görünür ASCII karakteri; dış boşluk temizliği; boş değer null; kontrol karakterleri reddedilir. Sayıya dönüştürülmez. |
| Tekrarlanan SKU | DB unique kısıtı vardı, anlaşılır hata yoktu | Yarış koşulunda da DB kısıtı geçerli; katalog yazım hatası güvenli 409 yanıtına çevrilir, SQL/veri sızmaz. |
| Tekrarlanan barkod | Şemada unique değildi | Tüm SKU'lar arasında aynı dolu barkodu taşıyan ürünleri bulan kontrol/filtre eklendi. Mevcut ERP verisi silinmez veya zorla benzersiz yapılmaz. |
| Arama | İlk 500 ürün içinde istemci araması; barkod yok | Sunucuda bütün katalog; ad, slug, marka, kategori, tüm SKU/barkodlar; 25 satırlı sayfalama. `%` ve `_` joker değil gerçek karakter aranır. |
| Kod inceleme | Yalnız ilk SKU görünüyordu | Tabloda ilk SKU/barkod ve toplam SKU sayısı; seçilen ürünün ilk 200 kodu salt okunur. Arama ikincil SKU'yu da bulur. |
| Veri kalitesi | Ayrı kontrol yok | Barkod eksik/tekrarlı, görsel eksik, açıklama eksik ve aktif pozitif stok yok filtreleri; kaynak/yayın/kategoriyle birleşir. İçe alınmış görseller ve panel görselleri birlikte dikkate alınır. |
| Dışa aktarma | Analitik raporlar vardı, katalog yoktu | Uygulanan filtrelerin bütün sonuçları için CSV/XLSX, en fazla 5000 ürün. Sınır aşılırsa 422; kısmi dosya üretilmez. Sayım ve satırlar aynı DB snapshot'ından. |
| Ürün bulma | Tek ürün dönüşü de ilk 500'ü tarıyordu | Kimlikle doğrudan sorgu; eski ürün kodları bulunabilir. |
| Netsis sahipliği | SKU/fiyat/stok/barcode backend'de korunuyordu | Koruma devam eder; açıklamada barkod da açıkça yazılır. B2C içerikleri değişebilir. |

Kodlar haricî GS1/GTIN tahsisi değildir. İç barkodlar desteklendiğinden her değere EAN kontrol hanesi kuralı dayatılmaz. Aynı barkodun paket/birim/varyant anlamı ERP sözleşmesi netleşmeden otomatik düzeltilmez. Filtreler uyarı verir, ürünleri kendiliğinden yayından kaldırmaz. Stok filtresi fiziksel pozitif aktif SKU stoğudur; rezervasyon düşülmüş satılabilir stok veya sevkiyat taahhüdü değildir.

CSV özgün kod metnini korur; Excel'in CSV'yi doğrudan açarken sayıya çevirmesi uygulamanın kontrolünde değildir. Başta sıfırlı kodlar için XLSX tercih edilir veya CSV sütunları metin olarak içe aktarılır. XLSX kod hücreleri metindir, fiyat/stok sayıdır. Formül görünümlü metin CSV'de güvenli işaretlenir, XLSX'te formül nesnesi değildir.

İhracat ürün başına **ilk SKU** içerir, tüm varyantların stok listesi değildir. Kod inceleme 200 SKU ile sınırlıdır; gerçek toplam görünür. Ürün formu ilk SKU'yu düzenler; tam varyant ekleme/silme ekranı bu teslim değildir. Katalog PDF/etiket üretimi eklenmedi; mevcut analitik CSV/XLSX/PDF ekranları korunur. Yeni tablo/migration veya gerçek sağlayıcı/veritabanı işlemi yoktur.

## 3. Kalan barkod ve katalog işleri — uygulayıcı sırası

### K1 — Varyant bazında yönetim (yüksek öncelik)

2 Ekim devamı: [N28](N28_VARYANT_YONETIMI.md) mevcut varyantların sayfalı SKU/barkod araması, ayrı düzenlemesi, kaynak/sürüm koruması ve silmeden pasife alınmasını ekler. K1'in yeni seçenek kombinasyonu/varyant oluşturma ve ambalaj birimi düzenleme kısmı henüz tamamlanmış değildir.

- Mevcut `catalog_skus`, seçenek/özellik tablolarını kullan; ikinci ürün tabanı kurma.
- SKU düzeyinde liste, arama ve ayrı düzenleme; renk/beden/ölçü kombinasyonu tekil olmalı. SKU oluştur/sil yerine satış geçmişi olan kodu arşivle.
- Manuel ve Netsis sahipliği SKU düzeyinde backend'de denetlensin. Yetki, optimistic version, audit ve arama/cache invalidation eklensin.
- Kutu/adet/gram birimini açıklığa kavuştur; aynı barkodun farklı paket karşılığı sessizce birleştirilmesin.
- Kabul: iki varyantlı ürün, sıfırlı kodlar, duplicate SKU yarışı, ERP alanına doğrudan API yazımının reddi, sipariş snapshot'ının eski kodu koruması, mobil kullanım.

### K2 — Barkod etiketi ve okuyucu (yüksek öncelik)

18 Ekim devamı: etiketler varyant seçeneklerini ve satış birimi/paket adedini basar; ürünün tüm varyantları tek tıkla eklenir ([N30 9. tur](N30_KATALOG_VE_GUNLUK_ISLER.md)). Gerçek yazıcı/okuyucu ve kamera okuma hâlâ yapılmadı.

- Doğrulanmış Code128/EAN kodlayıcısı kullan; rastgele çizgi çizme. Seçilen sembolojiye göre uzunluk/karakter/checksum doğrula.
- Yazıcı ölçüsü, mm, kenar boşluğu, sessiz bölge, kopya adedi ve A4/termal şablonları; ürün adı/SKU/barkod/fiyat seçimi; PDF veya yazdırılabilir çıktı.
- İç ürün kodunu resmî GTIN gibi üretme; kullanılacak GTIN tedarikçi/şirket kaynağından gelir.
- USB okuyucunun klavye girişiyle arama alanına yazması mümkün; bu teslimde fiziksel okuyucu testi yapılmadı. Kamera okuma ayrı izin/fallback ve cihaz testidir.
- Kabul: bağımsız barkod çözücü üretilen etiketi özgün değere çözer; baştaki sıfır korunur; 203/300 DPI gerçek yazıcı/okuyucu örneği; hatalı EAN basılmaz.

### K3 — Önizlemeli CSV/XLSX içe aktarma (yüksek öncelik)

18 Ekim devamı: satır sınırı 1000, eski süresi dolmuş önizleme planları temizlenir. Geri alma planı ve 1000 üstü parçalı aktarım açık.

- Dışa aktarma raporunu körlemesine import şablonu yapma. Sürüm numaralı, ürün/SKU kimliğini ayrı tutan şablon oluştur.
- Dosya boyutu/satır sınırı, metin kod sütunları, formül çalıştırmama, satır bazlı hata raporu. Ondalık/tarih/boş alan davranışı açık olsun.
- Önce dry-run: yeni/değişecek/atlanan/hatalı satırlar ve ERP sahipliği ihlali; onaylanan snapshot hash'iyle idempotent kalıcı job.
- Kaldığı yerden devam, audit, etkilenen satırları geri alma planı; bütün ürünleri silip yeniden yükleme yapılmaz.
- Kabul: 1000+ satır, 000 kod, tekrar dosya yükleme, yarıda kesinti, aynı SKU çakışması, farklı personelin eşzamanlı düzenlemesi, ERP fiyat/stok korunması.

### K4 — Katalog operasyonunu tamamla (orta öncelik)

- N25: kampanya ürün seçicisine tüm katalog üzerinde ad/SKU/barkod araması eklendi (sorgu başına ilk 25 sonuç). İlk açılış listesi 500 ile sınırlı kalır; arama bu sınırın dışındaki ürünleri bulur. Seçiciye sonuç sayfalaması sonraki iyileştirmedir.
- Kod incelemeye 200 üstü sayfalama, tüm SKU düzeyinde export, kaydedilmiş filtreler ve eksik zorunlu kategori özellikleri.
- Türkçe `I/İ/ı/i` arama davranışını production DB locale'inde doğrula; şu an PostgreSQL ILIKE davranışı geçerli. Kamu araması ayrı Elasticsearch akışıdır.
- 1k/10k/100k gerçekçi katalogla EXPLAIN ve süre ölç; filtreli count/duplicate kontrolünü ölçmeden büyük katalog performansı iddiası yapma. Gerekiyorsa trigram/index, cursor ve asenkron dışa aktarma ekle.

## 4. Bunların dışında öncelikli ürün geliştirmeleri

| Öncelik | İş | Uygulama / kabul ölçütü | Durum |
|---|---|---|---|
| P0 | Gerçek satış açılışı | N06 Netsis depo/fiyat sözleşmesi, N14 ödeme sandbox, webhook tekrar güvenliği, stok yarışı, N15 sipariş/fatura, N16 kargo etiketi/takip, N17 refund uzlaştırması; staging restore ve rollback provası | Dış bilgiler ve kabul kanıtı gerekli; mock başarı gerçek bağlantı değildir. |
| P1 | Sevkiyat operasyonu | Toplama listesi, SKU okutarak doğrulama, paket/desi, kargo etiketi, takip olayları ve tekrarlı webhook koruması | Sağlayıcı sözleşmesine bağlı kısmı ayrı bırak. |
| P1 | Kampanya koleksiyonları | A101 örneğindeki gibi tarihli koleksiyon; mevcut kampanya motoruyla ürün eşleştir; başlangıç/bitiş ve saat dilimi; mobil görsel/alt metin; süresi biteni otomatik gizle | N25 uygulandı: tarihli liste/detay, Yakında, otomatik görünürlük ve public ürün kapsamı. Özel afiş yükleme ve serbest çoklu ürün seçkisi sonraki iş. |
| P1 | Ürün karşılaştırma | Aynı kategoride 2–4 ürünün doğrulanmış özellik/fiyat/ölçü/garanti bilgisi; farklı ölçüleri eşitmiş gibi sunma; mobil sütun/çıkarma; stok değişirse yenile | N25 uygulandı: 2–4 ürün, varyant, gerçek özellikler, yalnız farklar, çıkarma ve fiyat/stok yenileme. Kategori verisinin eksikleri tamamlanmalı. |
| P1 | Stok habercisi | SKU bazlı abonelik, izin/iptal, oran sınırı, outbox ve tekrar önleme; pozitif stok geçişinde tek bildirim; gönderilemediyse başarılı deme | Gerçek e-posta sağlayıcısı ve izin akışıyla doğrulanmalı. |
| P2 | Doğrulanmış ürün yorumları | Satın alınan ürünle ilişki, moderasyon, kötüye kullanım sınırı, gerçek puan agregasyonu; iade edilmiş satın alım politikası açık | Yeni özellik; sahte başlangıç puanı ekleme. |
| P2 | Sepet hatırlatma | İzinli kullanıcı, tekil iş, satın alındıktan sonra iptal, gönderim sınırı, dönüşüm ölçümü | Önce bildirim teslimatı ve izinler. |
| P2 | Ticari analiz | Ürün satış dönüşümü, aramada sonuçsuz kelimeler, kampanya etkisi, iade oranı; ciro/refund/net satış ayrımı ve olay tekilleştirme | Satış/stok tahmini var; bu metriklerin tamamı mevcut değildir. |
| P2 | Yeniden sipariş / son gezilenler | Güncel fiyat/stok üzerinden yeniden sepete ekle; geçmiş sipariş tutarıyla ödeme alma. Son gezilenleri cihazda sınırlı tut, temizleme sun | Yeni geliştirme. |
| P3 | Dış pazaryeri kanalı | İstenirse 29 Harf ürünlerini Trendyol/Hepsiburada'ya gönderme, kanal SKU eşlemesi ve tek stok kaynağı | Çok satıcılı 29 Harf platformu kurmakla aynı iş değildir; şimdilik ertelenmiş. |

## 5. Test ve teslim kanıtı

- PostgreSQL/Testcontainers: 500 sınırı dışında ürün ve ikincil SKU/barkod arama, literal wildcard, sayfalama, geçersiz filtre, barcode sınırı/kontrol karakteri, sıfırlar, duplicate SKU rollback, ERP yazım rollback, kontrol filtreleri, rol/CSRF, 5000 üstü export reddi.
- Playwright: 320/1440 px filtre/sayfalama, kod inceleme, manuel kod PATCH ve Netsis koruması, hata/tekrar deneme, gerçek CSV/XLSX indirme ve dosyayı yeniden okuma.
- Ortak analitik indirme bileşeni async katalog sorgusunu bekler; mevcut analitik export regresyonları tekrar çalışır. OpenAPI yeni endpoint/yanıtları kapsar.
- Bu yerel ortamın Java/Next native çalıştırma kısıtı nedeniyle doğrulama GitHub Platform CI üzerinde yapılır. Doğrulanan kod `9faa34773b5346bcf1b7514479f9bd3a12b166ec`, [Platform CI 36489681285](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36489681285): altı iş başarılı; Java 63, admin 33, storefront 17, DB→API→storefront 4 test. 320/1440 px ekranlar görsel olarak incelendi; XLSX/CSV indirildi ve içerikleri yeniden okundu. İlk turdaki iki test seçicisi düzeltilmiştir. Detaylı kanıt ILERLEME kaydındadır.

## 6. GPT-5.6 Sol veya sonraki uygulayıcıya devir

Önce güncel main/PR ve ILERLEME kanıtını oku; bu belgeyi koddan bağımsız tamamlanmışlar listesi kabul etme. Öncelik K1 → K2 → K3; eşzamanlı dış servis bilgileri gelirse P0 kabulünü tamamla. Her iş kendi API yetki/veri testleri ve mobil/masaüstü kanıtıyla teslim edilsin. Main'e alma yetkisi canlıyı açma yetkisi değildir; N21'deki duraklatılmış deployment tetikleyicileri kullanıcı açıkça yayını istemeden geri açılmasın. Yeni migration gerekiyorsa mevcut V1–V14 dosyalarını değiştirme, sıradaki boş numarayı doğrula.
