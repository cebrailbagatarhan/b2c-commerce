# 29 Harf AVM — satış sistemi ve dönüşüm yol haritası

Güncelleme: **26 Eylül 2026, Europe/Istanbul**. Amaç, 29 Harf AVM'nin ürünlerini keşiften tahsilata, teslimattan iadeye kadar güvenilir biçimde satabileceği ve kendi personelinin yönetebileceği bir sistem kurmaktır. ikas'ın mağaza yönetimi yaklaşımı ile Trendyol/Hepsiburada'nın alışveriş deneyimi referanstır. Başarı ölçüsü ekran benzerliği değil, gerçek siparişin doğru ürün, tutar, stok ve belgeyle tamamlanmasıdır.

Bu belge aktif ürün ve mimari planıdır. [GOREVLER.md](GOREVLER.md) N00–N23 ana kapsamını, [UYGULAMA_PLANI.md](UYGULAMA_PLANI.md) güncel eksiklerin uygulanma sırasını ve kabul testlerini, [ILERLEME.md](ILERLEME.md) gerçekleşen teslimleri tutar. Görev kimlikleri birbirini tamamlar; yapılmış modüller yeniden yazılmaz.

## 1. Bağlayıcı hedef

- Satıcı 29 Harf AVM; başlangıç ürünü Türkiye'de TRY ile satış yapan tek satıcılı B2C mağazadır. Başka satıcı kabulü, komisyon/hakediş ve pazaryeri işletmeciliği bu sürüme dahil değildir. Trendyol/Hepsiburada'ya şirket ürünlerini aktaran satış kanalları sonraki aşamada eklenebilir.
- Mevcut B2B ticaret, cari hesap, bayi fiyatı ve iskonto işleyişi korunur. B2B müşterisini otomatik B2C üyeye dönüştürme veya B2B fiyatını halka açma yapılmaz.
- Yeni uygulama: **React + TypeScript + Next.js** mağaza ve personel paneli; **Java + Spring Boot** ticaret motoru. Repo adındaki Laravel eski uygulamayı tanımlar. Yeni PHP/Livewire modülleri veya Laravel→Java köprüsü oluşturulmaz.
- Netsis doğrulanmış ürün kimliği, perakende fiyat listesi ve depo hareketlerinin operasyon kaynağıdır. Vitrin içeriği ve internet siparişinin yaşam döngüsü yeni uygulamada yönetilir.
- Mevcut çalışma alanları geliştirilir. Analiz ZIP'i yardımcı kaynaktır; kullanıcı hedefinin, AGENTS.md'nin, güncel kodun veya test kanıtının yerine geçmez.
- Bu belgeyle canlı satış açılmaz. Satış açılışı aynı sürüm üzerinde dış servis ve operasyon kabulü tamamlanınca ayrıca gerçekleştirilir.

## 2. Başlangıç durumu ve kanıt

### 2.1 Şirket sitesi

26 Eylül incelemesinde `https://b2b.29harfavm.com.tr/` bu bulut tarayıcısında 502/connection refused verdi; tek yeniden yükleme de aynı sonucu verdi. `https://www.29harf.com/yeni-urunler` canlı tarayıcıda geçici servis dışı mesajı gösterdi. Bu, kullanıcıların tamamına ilişkin kesinti teşhisi değildir. Giriş sonrası ekranlar, canlı sepet, mobil davranış ve ödeme bu incelemede doğrulanamadı.

İndekslenmiş B2B ürün sayfasında geniş kategori ağacı, stok kodu, paket/adet ilişkisi, KDV/iskonto gösterimi ve cari koduyla bayi girişi görüldü. Sıfır görünen fiyatların gerçek satış fiyatı olduğu varsayılmadı. İndekslenmiş perakende sayfasında ürün kartları, üyelik, takip bağlantıları ve farklı alanlarda farklı ücretsiz kargo eşikleri vardı; bunlar güncel kampanya veya canlı hata kanıtı değildir. Dönüşüm için çıkarım: birim/paket, fiyat kanalı ve müşteri dili açıkça ayrılmalı; kargo vaadi tek kurala bağlanmalıdır.

Erişim açıldığında R06 kapsamında ana sayfa, iki kategori, iki varyantlı ürün, bayi girişi sonrası birim/fiyat görünümü ve mobil gezinme yeniden incelenir. Yetkili oturum gerekiyorsa güvenli giriş kullanılır; parola veya müşteri verisi rapora alınmaz. Bu gözlem boşluğu diğer geliştirmeleri durdurmaz.

### 2.2 Depoda bugün olanlar

İnceleme tabanı: [`71b22ed7`](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/commit/71b22ed7f91a7a947867269f515fe4c2e7b80a49).

| Alan | Mevcut temel | Tam satış sistemi için kalan |
|---|---|---|
| Mağaza | Next.js ana sayfa, kategori, detay, arama, hesap, sepet, checkout | Gerçek katalog sunumu, varyant seçimi, müşteri dili, kullanıcı kabulü |
| Katalog | Product/SKU, özellik/varyant/görsel, public projection, Redis | Yayına hazırlık kuralları, personel içerik/medya yönetimi, gerçek ürün verisi |
| Arama | Elasticsearch, Türkçe sorgu, filtre, öneri API'si, SQL fallback | Gerçek katalogla alaka testi, gerekli filtrelerin müşteri UI'si |
| Hesap | E-posta, parola, doğrulama/reset, adres, favori, session/CSRF | Production e-posta teslimatı, proxy güveni, gerçek kullanım kabulü |
| Alışveriş | BigDecimal fiyatlama, guest merge, checkout, rezervasyon/sipariş | Açık hatalar, kuponun siparişe bağlanması, ödeme sağlayıcısı |
| Sipariş sonrası | Geçmiş/timeline, operasyon token'ıyla sevkiyat girdisi | Personel sevkiyat akışı, paket satırları/adetleri, iptal/iade/refund |
| Yönetim | Personel giriş/roller, üye/sipariş görünümü, bildirim retry, tahminler | Katalog/kampanya/medya, sevkiyat/iade, entegrasyon ekranları |
| Kalıcı işler | Katalog, arama, bildirim outbox/worker; ödeme uzlaştırma kuyruğu | Rezervasyon zamanlayıcısı ve ödeme uzlaştırma yürütücüsü |
| Dış sistemler | Disabled Netsis adapter'ı, ödeme domain temeli | Yetkili Netsis bağlantısı, ödeme sandbox'ı, fatura ve kargo kabulü |
| Kalite | Ayrı PHP/Platform CI, Testcontainers ve Playwright | Compose kalıcılık, yeni regresyonlar, admin E2E, staging/restore/yayın provası |

[PR #23](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/pull/23) inceleme anında **açık**, main'e alınmamıştı. İndirim dağıtımı, kupon yarış koşulu, rate-limit kaydı, CSRF, sepet birleştirme, tekrarlı SKU, checkout adres/KDV fingerprint'i ve ortak UI CI tetikleyicisi düzeltmelerini içerir. Son commit `692e26f3`; [Platform CI](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36249089448) ve [legacy CI](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36249089433) başarılıdır. Önceki kod koşusunda 51 Java ve 5 DB→API→browser testi raporlanmıştır; bu sayı kapsama yüzdesi veya canlı satış kabulü değildir.

### 2.3 Eski raporların kullanım kararı

“%84 eksik” hesabı yeni Java/React işlevlerini Laravel'de aradığı için başlangıç ölçüsü olarak kullanılmaz. Hesap/sepet/arama/checkout'u sıfırdan PHP'de yazma; ürün tablolarını birleştirme; React paketini silme; sürümleri varsayımla düşürme önerileri uygulanmaz. Livewire 4'teki yıldırım karakterli dosyalar bozuk isim kabul edilmez, Alpine ikinci kez yüklenmez. Gerçek dış entegrasyon eksikliği doğrudur; diğer iddialar doğru katmanda yeniden üretilebilir kanıtla ele alınır.

## 3. B2B deneyiminden B2C deneyimine dönüşüm

| Mevcut iş kavramı | Yeni mağazada karşılığı | Uygulama kararı |
|---|---|---|
| Cari koduyla bayi girişi | E-posta ile tüketici hesabı | Bayi girişine ayrı bağlantı; hesap/veri sınırı korunur |
| Bayiye özel fiyat/iskonto | KDV dahil perakende fiyatı | Netsis B2C listesi; maliyet ve bayi indirimi public DTO'ya girmez |
| Stok kodu ağırlıklı başlık | Anlaşılır ürün adı, marka, kullanım ve özellik | SKU iç kimlik olarak korunur; başlık editoryal alandır |
| Paket, koli, adet dönüşümü | Müşterinin ne satın aldığının açık gösterimi | “1 paket = 5 adet” örneğinde fiyatın birimi tüm akışta aynıdır |
| ERP kategori ağacı | Alışveriş niyetine göre kategori ağacı | ERP eşlemesi korunur; vitrin kategorisi ayrıca yönetilir |
| Fiyat/KDV/iskonto tablosu | Fiyat, seçenek, stok, teslimat ve güven bilgisi | Ayrıntı gerektiğinde açılır; teknik hesap metni yerine müşteri dili |
| Toptan sipariş alışkanlığı | Mobil keşif→sepet→ödeme | Zorunlu cari, bayi onayı ve B2B bakiye mantığı tüketiciye taşınmaz |
| Cari ekstre/ödemelerim | Siparişlerim, faturam, teslimatım, iadem | Finansal ve lojistik durum ayrı gösterilir |
| Tek görsel | Galeri ve varyanta uygun medya | Yetkili varlıklar; eksik gerçek fotoğraf yerine sahte fotoğraf yok |
| Dağınık personel takibi | Tek operasyon kuyruğu | Ödeme/ERP/kargo/iade istisnaları sahip ve geçmişiyle görünür |
| Elle kampanya metni | Kuraldan üretilen kargo/kampanya anlatımı | Banner, sepet ve checkout aynı etkin kuralı kullanır |
| Şube stokları | İnternetten satılabilir stok | Satışa dahil depo/şube doğrulanır; tüm depolar otomatik toplanmaz |

## 4. Müşteri mağazasının ekran ve davranış sözleşmesi

### 4.1 Ana sayfa ve gezinme

29 Harf AVM logosu, belirgin arama, kategori menüsü, hesap, favori ve sepet temel sayfalarda tutarlıdır. Mobilde menü ve arama tek elle kullanılabilir. Kampanya alanı ürünleri aşağı iten dev bir afişe dönüşmez; kategori kısayolları ve ürün grupları hızlıca görünür.

İlk önerilen vitrin grupları: Ev ve Mutfak, Temizlik, Küçük Ev Aletleri, Kırtasiye ve Ofis, Oyuncak, Hırdavat ve Bahçe; diğer gruplar veri/operasyon hazır oldukça eklenir. Bu liste bir kategori taslağıdır. “Lux/Muhtelif” gibi ERP sınıfları doğrudan müşteri navigasyonu kabul edilmez. Ürün birden çok vitrinde bulunabilir; ana kategori ve canonical URL kararlıdır.

Yeni gelenler ve kampanyalar gerçek yayın tarihi/kuralından beslenir. Çok satan, son ürün, yüzde indirim, yıldız ve yorum sayısı ancak doğrulanmış veriyle gösterilir. Güven mesajları gerçek kargo kuralı, destek kanalı ve satıcı kimliğidir.

**Kabul:** 390 ve 1440 px'de ana sayfa→kategori→ürün çalışır; menü klavyeyle açılır/kapanır; yatay taşma yoktur; boş vitrin ve yükleme hatası görünürdür.

### 4.2 Arama ve ürün listesi

Arama ad, marka, SKU ve barkodu destekler. Türkçe karakter/ascii ve yaygın yazım hataları değerlendirilir. Kategori, marka, fiyat, stok ve kategoriye özgü özellik filtreleri URL'de korunur. Sıralama fiyat, yenilik ve alaka üzerinden yapılır; “en çok satan” gerçek satış verisi hazır olduğunda açılır. Mobil filtre çekmecesi seçili filtre sayısını ve temizlemeyi gösterir.

Sıfır sonuçta sorgu/filtreler korunur; öneri ve filtre kaldırma sunulur. Öneriler klavye, Escape ve ekran okuyucuyla çalışır; geç gelen eski yanıt yeni sorguyu ezmez. Elasticsearch çalışmazsa SQL fallback kontrol edilir; ödeme fiyatı arama indeksinden alınmaz.

**Kabul:** İşletmenin gerçek katalogdan hazırladığı en az 30 sorgu; SKU/barkod tam eşleşmesi; birleşik filtre; kararlı sayfalama; draft ürünün görünmemesi; motor kesintisinde anlaşılır sonuç.

### 4.3 Ürün detayı ve varyant

Galeri, okunur başlık, marka, seçilebilir varyant, KDV dahil fiyat, satış birimi/paket içeriği, stok durumu, teslimat kuralı, açıklama ve özellikler bulunur. Özellik ihtiyacı kategoriye göre değişir: kapasite/güç, ölçü/malzeme, renk/beden, yaş grubu veya paket içeriği gibi alanlar kaynak veriye dayanır.

Mevcut `catalog-data.ts` ilk fiyatlı varyantı tek ürüne indirger. Bu tamamlanmış varyant deneyimi değildir. Tüm satılabilir seçenekler korunmalı; seçim, fiyat, görsel, stok ve sepete giden SKU birlikte değişmelidir. İlk varyant stoksuzken diğerini satın almak mümkün olmalıdır. Seçilemeyen kombinasyon açıkça belirtilir.

Satışa uygunluk yalnız fiyatın null olmaması değildir: onaylı B2C fiyatı, tanımlı satış birimi, güncel stok kaynağı, aktif SKU ve vitrin yayın kararı birlikte değerlendirilir. Sıfır bedelli ürün özel iş kuralı yoksa satışa açılmaz. ERP'de görülen her ürün otomatik internet satışı onayı sayılmaz.

**Kabul:** İki farklı fiyatlı/stoklu varyantta doğru SKU; birim/paket miktarı sepet/sipariş/Netsis boyunca tutarlı; stoksuz varyant için anlaşılır UI; mobil satın alma çubuğu içeriği kapatmaz.

### 4.4 Sepet ve checkout

Misafir sepeti mevcut sunucu altyapısını kullanır. Adet/silme, kupon sonucu, kargo eşiği ve toplam aynı sunucu teklifinden beslenir. Girişte birleştirme ürün kaybetmez; kapasite sorunu açıklanır. Stok/fiyat değişikliği gösterilir.

İlk satış sürümünde mevcut müşteri hesabı akışı korunur; girişten sonra sepet ve checkout'a dönüş kesintisizdir. **Misafir sepeti ile üyeliksiz ödeme aynı özellik değildir.** Üyeliksiz ödeme, tek kullanımlık sipariş erişimi, iletişim doğrulama ve sonradan hesap bağlama tasarımıyla sonraki iyileştirmedir.

Checkout: adres→teslimat→özet/koşul→güvenli ödeme. Gereksiz alan istenmez; kurumsal fatura yalnız gerçek fatura sözleşmesiyle açılır. Kargo/indirim sürprizi son adıma bırakılmaz. Alan hatasına odaklanılır, geri dönünce form korunur, çift tıklama tek sipariş üretir.

Onay müşterinin **gördüğü teklif sürümüne** bağlanır. Aynı toplamla adres, SKU, KDV veya teslimat değişse de onay yenilenir. Ödeme dönüşünde “başarılı” URL'si yeterli değildir; sunucu doğrulayana kadar bekleniyor ekranı vardır. Dönüşten önce webhook, tekrar webhook ve bağlantı kesintisi ayrı test edilir.

**Kabul:** Eski teklifle onay alınamaz; başka hesaba ait adres kullanılamaz; toplam kuruşuna kadar tutar; başarısız/iptal/zaman aşımı tekrar güvenlidir; ödeme sonrası sonradan sepete eklenen ürün kaybolmaz.

### 4.5 Hesap, sipariş sonrası ve destek

Adresler, favoriler, sipariş listesi ve güvenlik işlemleri bulunur. Sipariş detayı ödeme, hazırlanma, paket, takip, fatura, iptal ve iadeyi anlaşılır sırayla gösterir. Bir siparişin birden fazla paketi olabilir; her paketin hangi satır/adedi taşıdığı bilinmelidir.

İade: satır/adet seçimi→neden→talep→operasyon değerlendirmesi→fiziksel kabul→geri ödeme. Para iadesi ve ürün kabulü aynı durum alanına sıkıştırılmaz. Destek talebi siparişe bağlanır; müşteri başka sipariş anahtarını bilse de içeriğini göremez.

**Kabul:** Yanlış kullanıcıya 404/403; çoklu paket doğru satırları gösterir; sevk edilen ürün basit iptalle stok artırmaz; kısmi iade ikinci refund üretmez; müşteri bekleyen işlemin nedenini görür.

## 5. Şirketin günlük işi: personel paneli

Panel yalnız satış grafiği değildir. Personel aşağıdaki işleri API/veritabanına elle dokunmadan tamamlayabilmelidir.

| İş alanı | İlk satış sürümünde işlem | Koruma |
|---|---|---|
| Günlük özet | Bekleyen ödeme/ERP/sevkiyat/iade ve başarısız işler | Her sayının filtrelenmiş kayda açılması |
| Katalog | Ara, taslak düzenle, önizle, yayınla/pasifleştir | B2C alanları ile Netsis alanlarının ayrılması |
| Medya | Yükle, sırala, alt metin, varyanta bağla | Tür/boyut, yetki, yetim dosya temizliği |
| Kampanya | Tarih, kupon, kullanım limiti, kargo kuralı, vitrin | Kural çakışması/önizleme, audit, tutar limiti |
| Sipariş | Durum/ödeme/ERP filtresi, detay ve geçmiş | PII yalnız gerekli rolle görülür |
| Depo | Toplama, paketleme, eksik ürün ve sevkiyat | Yanlış SKU/adet, tekrarlı paket ve fazla sevkiyat engeli |
| Kargo | Taşıyıcı/takip, çoklu paket, teslimat istisnası | Doğrulanmış URL ve durum kaynağı |
| İade | Talep, fiziksel kabul/red, iade edilebilir tutar | Tahsilat aşılmaz; stok kararı ayrı |
| Entegrasyon | Son sync, veri yaşı, hatalı SKU, export/refund retry | Kör tekrar yerine idempotency/uzlaştırma |
| Bildirim | Gönderim sonucu, hata, güvenli tekrar | Yanlış/tekrarlı finansal bilgi gitmemesi |
| Personel | Rol, etkinlik, oturum sonlandırma | API yetkisi, aktör ve sebep kaydı |
| İş raporları | Tahsilat, iadeler, net satış, stok riski | Tahmin ile gerçekleşen verinin ayrılması |

Rol matrisi: yönetici izinleri yönetir; içerik personeli yayın/medya ile sınırlıdır; depo paket/sevkiyat yapar; destek müşteri/sipariş/iade talebini inceler; finans veya yetkili yönetim refund ve mutabakat yapar. Mevcut ADMIN/MANAGEMENT/SUPPORT/WAREHOUSE bu matrise eşlenir; eksik izinler migration ve negatif API testleriyle eklenir. UI'de düğme gizlemek yeterli değildir.

Yüksek etkili işlemde önce özet, sonra kayıtlı sonuç gösterilir. İade tutarı, manuel stok müdahalesi veya rol değişikliği sessiz yapılmaz. ERP fiyatı panelde elle ezilmez; farklı sahiplik gerekiyorsa iş kararı ve audit gerekir.

## 6. Katalog ve veri hazırlığı

| Alan | Otorite | Kontrol |
|---|---|---|
| ERP stok/SKU kimliği ve temel birim | Netsis | Benzersiz dış anahtar/eşleme |
| B2C fiyatı, para birimi, KDV | Doğrulanmış Netsis listesi | Kaynak/tarih; bilinmeyen semantiği yayınlama |
| Fiziksel stok/depo | Netsis | Dahil edilen depolar, versiyon, tazelik |
| İnternet rezervasyonu | Commerce API | Süre, sipariş, atomik tüketim/serbest bırakma |
| Satış birimi/paket katsayısı | Netsis + onaylı kanal eşlemesi | Tek dönüşüm; faturada/adette aynı anlam |
| Başlık/açıklama/SEO/galeri | B2C içerik operasyonu | ERP güncellemesiyle silinmez |
| Vitrin kategori/yayın/kampanya | B2C operasyonu | Önizleme, sürüm, zamanlama, audit |
| Sipariş adres/fiyat/satır snapshot'ı | Commerce API | Kaynak kaydı sonradan değişse de korunur |
| Tahsilat/refund gerçeği | Sağlayıcı + yerel kayıt | İmza, tutar, para birimi, olay/işlem kimliği |
| Fatura/ERP belge kimliği | Onaylanmış Netsis/fatura akışı | Siparişe tek hedef belge ilişkisi |

Önerilen pilot işletmenin onayladığı **200–1.000 satılabilir SKU**; bu mevcut canlı ürün sayısı iddiası değildir. 10.000 ve 50.000 sentetik SKU ile ayrı kapasite deneyi yapılır. Çok ürün bulunması tüm ürünlerin internet satışına hazır olduğu anlamına gelmez.

Pilot SKU için: kimlik/barkod, tüketici başlığı, kategori, satış birimi/katsayı, KDV, B2C fiyatı, depo/stoğun yaşı, desi/ağırlık veya tarife sınıfı, yetkili galeri ve iade operasyon sınıfı tamamlanır. Import satır bazlı hata verir; dry-run değişecek/yayınlanamayacak kayıtları gösterir. Tüm parti sessiz başarıya dönüştürülmez.

## 7. Ticaret doğruluğu ve entegrasyon

### 7.1 Değişmez kurallar

1. İstemci fiyatı otorite değildir. BigDecimal/NUMERIC ile satır net+KDV=brüt; indirimlerin toplamı teklif indirimine; ürün+kargo toplamı tahsilata eşittir.
2. Aynı sipariş, ödeme olayı, ERP ihracı veya refund tekrarında ikinci finansal etki oluşmaz. Anahtar müşteri/sipariş/işlem kapsamını taşır.
3. Son stok paralel alıcılara iki kez satılmaz. Fiziksel stok, rezervasyon ve ERP hareketi iki kez düşülmez.
4. Geç tahsilat otomatik sevkiyat değildir; uzlaştırma, gerekiyorsa idempotent refund ve operasyon görevi gerekir.
5. Yeni sepet/checkout eski ödeme callback'inin temizleme veya kapatma hedefi olamaz.
6. İade talebiyle stok artmaz; fiziksel kabul ve Netsis hareketi ayrı doğrulanır.
7. DB commit olmadan dış iş gönderilmez. Harici yanıt belirsizse kör tekrar yerine sorgulama yapılır.
8. Başarılı CI gerçek Netsis/ödeme/kargo kabulünün yerine geçmez.

### 7.2 Netsis

[NETSIS_ENTEGRASYON.md](NETSIS_ENTEGRASYON.md) geçerlidir. Ürün/fiyat/stok desteklenen REST/NetOpenX→Java sync→PostgreSQL projection üzerinden ilerler. Sayfa açılışı ERP'yi çağırmaz. Windows/COM gerekiyorsa kontrollü bridge ayrı tasarlanır.

Firma, şube, depolar, B2C fiyat listesi, birim/KDV, delta versiyonu ve belge tipi doğrulanmadan adapter üretimde başarılı sayılmaz. Full sync yarım kalınca toplu silme yapmaz. Veri yaşı eşiği/source hatası checkout'u gerektiğinde durdurur; vitrin son bilinen veriyle kalabilir. Eşikler işletmeyle belirlenir.

İhraç sabit dış anahtar ve outbox kullanır. ERP kabul edip yanıt kaybolursa aynı anahtarla sorgulanır. Gerçek test belgesi, ikinci denemede tek belge ve fiziksel stok uzlaştırması kabul kanıtıdır.

### 7.3 Ödeme, fatura ve kargo

Seçilen sağlayıcıda hosted/tokenized ödeme, 3DS, imzalı webhook, event deduplication, tutar/para birimi eşlemesi ve provider sorgusu uygulanır. Kart verisi DB/loglara girmez. Taksit/havale yalnız onaylı iş akışı ve gerçek sağlayıcı desteğiyle açılır.

Fatura kesen sistem belirlenir. Belge erişimi sahiplik kontrolünden geçer; tahmin edilen numarayla açık dosyaya erişilmez. Kargo tarifesi bölge/desi/ağırlık veya onaylı basit kuralla tek kaynaktan hesaplanır. Taşıyıcı API'si hazır değilse yetkili personel gerçek takip bilgisini girebilir; bu yöntem de uçtan uca test edilir.

## 8. Teknik yapı ve işletilebilirlik

| Katman | Yol | Sorumluluk |
|---|---|---|
| Müşteri UI/BFF | `apps/storefront` | SSR, etkileşim, session/cookie aracılığı |
| Personel UI/BFF | `apps/admin` | Rol bazlı iş ekranları |
| Tasarım | `packages/ui` | Ortak bileşen, marka, erişilebilirlik |
| Ticaret motoru | `services/commerce-api` | İş kuralı, yetki, transaction, worker |
| Sözleşme | `contracts/openapi` | API alanları, hatalar, tip üretimi |
| Ortam | `infra` | Yerel/staging/production ve operasyon yönergeleri |

PostgreSQL/Flyway kalıcı kaynaktır; Redis ve Elasticsearch yeniden üretilebilir kopyalardır. Medya S3 uyumlu depo/CDN'dedir. İlk sürüm modülleri ayrılmış tek backend'dir. Mikroservis/Kafka/Kubernetes ancak ölçülmüş gereksinimle ADR konusu olur.

Sürümler lockfile/wrapper ile sabitlenir; güncelleme resmi sürüm/güvenlik kaynağıyla yapılır. Hayali sürüm varsayımıyla downgrade yapılmaz. Eski Dockerfile/PHP CI yeni mağazanın yayını sayılmaz.

Production'da güvenilir proxy/IP zinciri, güvenli cookie, preview/test token/seed kapatma, personel oturumu, redakte log, correlation ID, worker gecikmesi/ölü iş alarmı, veri tazeliği, provider hata oranı ve backup yaşı görünür olur. Finansal olay kaybolurken genel health=UP yeterli değildir.

## 9. Teslim sırası ve bitiş kapıları

| Teslim | N kapsamı / güncel kartlar | Sonuç | Bitiş kapısı |
|---|---|---|---|
| A — Güvenilir temel | N01, N10–N13 / R00–R05 | Regresyonlar, kupon/worker/snapshot, güvenli ortam | Yeni regresyonlar+CI; veri kaybı/çift etki yok |
| B — Gerçek 29 Harf vitrini | N02–N08 / R06–R07 | Varyant, birim, içerik, Netsis katalog | Pilot SKU, API/browser, N06 EXT |
| C — Tahsilat ve ERP | N14–N15 / R08–R09 | Güvenli ödeme, tek ERP belgesi, fatura | Sandbox başarı/ret/timeout/tekrar, stok mutabakatı |
| D — Günlük operasyon | N16–N19 / R10–R13 | Kargo, iade/refund, panel, bildirim | Rol matrisi+DB/API/browser+ilgili EXT |
| E — Yayın | N20–N22 / R14–R15 | SEO/erişilebilirlik, restore, kontrollü satış | Aynı release satış→iade ve geri dönüş provası |
| F — Büyüme | N23 / R16 | Üyeliksiz ödeme, otomasyon, kanallar | Ölçülmüş ihtiyaç ve özellik kabulü |

N06 bilgisi beklenirken R01–R06, R12'nin bağımsız ekranları ve R14 ilerler. Ödeme hesabı beklenirken provider sözleşmesi, güvenlik testleri ve iade domain'i hazırlanır; EXT tamamlandı işaretlenmez. İlk hedef yeniden N00 scaffold'u yapmak değildir.

Süre tahmini ilk paketlerin gerçek iş miktarı görüldükten sonra yapılır. Rastgele hafta yazmak yerine bağımlılık, test kapısı ve dış girdi izlenir. Her PR tek incelenebilir teslim olmalıdır.

## 10. Başarı ölçümü ve satış açılışı

Olaylar: ürün görüntüleme, arama/sonuçsuz arama, varyant seçimi, sepete ekleme, checkout adımları, ödeme girişimi/sonucu, ERP aktarımı, sevkiyat ve refund. PII event payload'una yazılmaz; browser/sunucu satın alma olayı sipariş kimliğiyle tekilleştirilir. Bekleyen sipariş, tahsilat ve refund sonrası net satış ayrılır.

Başlangıç hedefleri: kontrollü mobil ölçümde LCP ≤2,5 s, CLS ≤0,1; saha verisi oluşunca p75 INP ≤200 ms. API/worker hedefleri pilot yüküne göre belirlenir; cihaz, ağ, veri hacmi, eşzamanlılık, p95 gecikme ve hata oranı kaydedilir. Ölçülmemiş hedefe “geçti” yazılmaz.

Yayın öncesi kanıtlar:

- Açık kritik finansal/stok/yetki/veri kaybı hatası yok; release commit'iyle eşleşen test sonuçları var.
- Gerçek Netsis test ürünü/fiyatı/deposu ve tek sipariş belgesi doğrulanmış.
- Ödeme sağlayıcısında 3DS başarı/ret/iptal, timeout, tekrar/geç webhook ve refund doğrulanmış.
- Kargo/çoklu paket, iade ve e-posta kontrollü testte tamamlanmış.
- İşletmenin onayladığı satış, teslimat, iade, gizlilik ve iletişim içerikleri sürümlenmiş. Hukuki süre/kampanya vaadi model tarafından uydurulmamış.
- Boş ortam kurulumu, veri yükseltme, yedekten dönüş ve yeni siparişleri koruyan rollback provası yapılmış.
- Production'da fixture/preview/test token/test ödeme kapalı; worker sahipleri/alarmlar hazır.
- B2B ve varsa eski perakende kanalının URL/veri/yazıcı sahipliği belirli; çift tahsilat/ERP ihracı yok.

Yayın kontrollü ürün grubuyla başlar. Operasyon sorumlusu ödeme, stok, ERP ve kargo kuyruklarını izler. Geri dönüş yalnız eski container'ı başlatmak değildir: açılış sonrası siparişler, callback'ler ve bekleyen outbox işleri korunur.

## 11. Kaynaklar ve kanıt sınırı

26 Eylül 2026 incelemesi:

- [29 Harf B2B ürünü](https://b2b.29harfavm.com.tr/stok/04081283): indekslenmiş içerik; canlı UI erişimi sağlanamadı.
- [29 Harf perakende](https://www.29harf.com/yeni-urunler): indekslenmiş içerik ve canlı servis dışı mesajı ayrı gözlemlerdir.
- [ikas özellikleri](https://ikas.com/tr/e-ticaret-paketleri), [kargo ayarları](https://support.ikas.com/tr/kargo-ayarlari): yönetim kapsamı referansı; satın alma/fiyat tavsiyesi değildir.
- [Trendyol iade](https://www.trendyol.com/yardim/iade), [Hepsiburada](https://www.hepsiburada.com/): alışveriş ve işlem görünürlüğü referansı; marka varlıkları kopyalanmaz, iç mimarileri biliniyor iddiası yapılmaz.
- [PostgreSQL Docker](https://hub.docker.com/_/postgres): 18+ veri dizini/volume değişikliği; R01 gerekçesi.

Bu güncelleme ürün/uygulama planıdır; yeni runtime düzeltmesi, canlı site onarımı, dağıtım veya tamamlanmış dış entegrasyon kanıtı değildir. Sonraki uygulayıcı [UYGULAMA_PLANI.md](UYGULAMA_PLANI.md) R00'dan başlayıp güncel main ve açık PR'ları tekrar kontrol eder.
