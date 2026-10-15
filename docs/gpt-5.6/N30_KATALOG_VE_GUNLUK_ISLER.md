# N30 — Katalog ve günlük işler

2 Ekim 2026. PR #41, taban main `ab0607a8accd129fe4162f7e2d0bd8ae11e5c26d`. Canlıya alma talimatı yok; geliştirme ve izole CI kapsamıdır.

## Kullanım

- **Ürünler → Varyantlar → Yeni varyant oluştur:** seçenekleri ara/seç veya yeni özellik/seçenek tanımla. Aynı özellikten tek seçenek, en fazla altı özellik. SKU ve barkod metindir. Yeni varyant varsayılan pasiftir. Ürünün tek mevcut satış birimi devralınır. Karma birimli ürünler ve Netsis kaynaklı ürün/SKU kayıtları değiştirilmez.
- **Ürünler → Excel / CSV ile toplu aktar:** şablonu indir, 1–200 satır ve en fazla 2 MB dosya seç, önce önizle. Yeni SKU için ad/adres/kategori/marka gerekir; yeni ürün taslak açılır. Mevcut manuel SKU için barkod/fiyat/stok/KDV güncellenir; kategori/marka/açıklama boş bırakılır. Boş barkod mevcut barkodu temizler; önizleme bunu gösterir. Fiyat/KDV iki, stok üç ondalık basamak; binlik ayırıcı yok. Excel SKU/barkod hücreleri metin olmalıdır. Formüller ve karmaşık hücreler reddedilir.
- Önizleme oluşturan personel tarafından 30 dakika içinde uygulanabilir. Onaydan önce eski/yeni değerler ve hatalar görünür. Bir hata, süre aşımı, eski SKU sürümü veya DB çakışması varsa tüm aktarım geri alınır. Aynı onayın tekrar gönderilmesi ikinci kez uygulamaz. Dosya yüklemek yayınlama işlemi değildir.
- **Kategori/arama:** kategoriye bağlı gerçek marka ve özellik seçenekleri, fiyat ve sıralama URL'de tutulur; sayfa geçişinde kaybolmaz. API modunda filtreler bütün katalogda çalışır. Demo kategori görünümü önceki fixture akışını korur. Elasticsearch'ün mevcut yazım toleransına ek olarak SQL yedeği de en az üç karakterli ürün adı aramalarında trigram benzerliği kullanır. Kısa sorgular ve `%`/`_` karakterleri joker olarak genişletilmez. SKU/barkod tam eşleşmesi önce gelir.
- **Ürün detayı:** fiyatlı, aktif varyant seçimi fiyatı, stok durumunu, görünen SKU/barkodu ve sepete eklenen SKU'yu birlikte değiştirir. İlk seçim stoklu varyanttır; tükenen seçenek görülebilir ama sepete eklenemez.
- **Panel özeti → Günlük iş listesi:** içerik ekibine fotoğraf/fiyat eksikleri, depoya aktif rezervasyonlardan sonra beş birim ve altı stok, desteğe ödenmiş/gönderilmemiş siparişler ve yeni iadeler gösterilir. Yönetim tüm grupları görür. Sayılar tüm ilgili kayıtları, örnek listeler ilk beş kaydı kapsar. Yenileme düğmesi güncel sayıları getirir; hata sıfır iş gibi gösterilmez.

## Veri ve sınırlar

V17 önizleme tablosunu ekler, V18 PostgreSQL `pg_trgm` uzantısını etkinleştirir. Önceki migration dosyaları değişmez. Migration kullanıcısının uzantı kurma yetkisi staging hazırlığında doğrulanmalıdır. Uzantı önceden başka şemada kurulmuşsa `public` şemasıyla uyum staging'de kontrol edilir. [PostgreSQL pg_trgm](https://www.postgresql.org/docs/current/pgtrgm.html).

İçe aktarım tüm veriyi tek transaction'da işler; ürün/SKU kilitleri sabit sırada alınır. Önizleme başka personele gösterilmez. Rol/CSRF backend'de denetlenir. Katalog audit, arama outbox ve commit sonrası cache temizliği korunur. Barkod çakışmaları önizleme/uygulama sırasında kontrol edilir; katalog genelinde yeni bir benzersiz barkod DB kısıtı eklenmez. SKU ve ürün adresi DB benzersizlik kısıtları geçerlidir.

Aktarım, mevcut SKU ticari alanlarını güncelleme ve tek SKU'lu yeni taslak ürün oluşturma kapsamındadır. Var olan ürüne yeni seçenekli SKU için varyant ekranı kullanılır; ambalaj birim dönüşümü ve Netsis'e yazma yapılmaz. Önizleme kayıtları bu sürümde otomatik silinmez. Gerçek ödeme/Netsis/kargo/e-posta sağlayıcısı kabulü ve canlı geçiş kapıları ayrı kalır.

## Doğrulama

İlk varyant oluşturma commit'i `757678fc9f5cfe65fe0256c46bfe130ba7d09b51`, Platform CI 37027127109 altı işte başarılı.

İlk birleşik çalışma (`3ffb22ff3166a31e679a09d48839aada365637cc`, CI 37030326266) 107 Java/PostgreSQL testini hatasız geçirdi. OpenAPI, mağaza typecheck/build/browser ve volume/backup-restore işleri başarılı. Panel browser dosyasındaki CJS/ESM test yükleme hatası ile kategori seçim kutularındaki erişilebilir ad eksikliği düzeltildi. Sonraki kontrolde günlük iş listesi eklendiği için eski panel fixture/istek beklentileri güncellendi ve uyarı seçicileri ilgili ekranla sınırlandı. 320 px aktarım ekranındaki dosya girişinin grid taşması giderildi. Nihai kabul aşağıdaki başarılı çalışmayla tamamlandı.

3 Ekim 2026'da Railway admin/API/storefront servislerinde yalnız `/__manual_release_only__/**` watch pattern'i yeniden okundu. Servis ayarı, deployment ve üretim veritabanı değiştirilmedi.


3 Ekim 2026 nihai kod: `4ee7aabccbbb5c2118409988c06701347417d994`.
[Platform CI 37109004725](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/37109004725) altı işte başarılı:

| Kanıt | Sonuç |
|---|---|
| Java / PostgreSQL Testcontainers | 107 test, 0 hata, 0 atlama |
| Panel Playwright | 54 test |
| Mağaza Playwright | 20 test |
| Gerçek DB → API → mağaza | 9 test |
| OpenAPI üretim/typecheck, iki Next.js build/typecheck | Başarılı |
| PostgreSQL volume ve izole backup/restore | Başarılı |

Aktarımda önizlemenin kataloğa yazmaması, taslak açılışı, tekrarlı onay, başka personel/CSRF/rol engeli, eski sürüm/süre aşımı, hatalı sayılar/ERP/mükerrer satır ve son satırdaki DB hatasında önceki satırın rollback'i doğrulandı. Yazım toleransı, kategori kapsamı, pasif varyant/taslak görünmezliği ve rol bazlı iş grupları PostgreSQL üzerinde sınandı. Gerçek API ile import → yayınlanan test ürünü → yeni seçenekli SKU → kategori filtresi → seçili SKU'nun sepete gönderilmesi geçti.

CI artifact `admin-browser-review` (11269365789) içindeki 320/1440 px aktarım ve günlük iş ekranları; `n07-n12-db-api-storefront` içindeki 390 px kategori/varyant görüntüleri incelendi. Bu veriler sentetik CI verileridir. Son kanıt commit'i yalnız belgelerdir; doğrulanan uygulama kodunu değiştirmez. Canlı deployment, üretim migration veya gerçek sağlayıcı işlemi yapılmadı.

## 5. tur: N24 K4 katalog operasyonu (teslim edilenler)

- **Kod incelemesi:** `/urunler/kodlar` her SKU için ayrı satır gösterir; sayfalama sunucudadır (`page` veya keyset `after`), toplam gerçektir. Ürün düzenleme ekranındaki "Ürünün SKU ve barkodları" listesi artık sayfalıdır (ilk 200 sınırı kalktı). Barkod/stok kontrolleri (`MISSING_BARCODE`, `DUPLICATE_BARCODE`, `NO_STOCK`, `NO_STOCK_ACTIVE`) SKU düzeyinde yalnız sorunlu SKU'ları, diğer kontroller ürünün tüm SKU'larını listeler. Serbest metin SKU/barkodda yalnız o SKU'yu, ürün adı/marka/kategoride ürünün tüm SKU'larını getirir.
- **Tüm SKU dışa aktarma:** `GET /api/v1/admin/catalog/skus/export?format=xlsx|csv` ve ürün listesiyle aynı filtreler. Sunucuda tek REPEATABLE READ snapshot'tan akıtılır; Türkçe başlıklar; SKU/barkod metin hücresi (XLSX `@` biçimi, baştaki sıfırlar korunur); CSV formül korumalı (kesme işareti, UTF-8 BOM, `;`). `catalog.export.max-skus` (varsayılan 250000) aşılırsa dosya hiç üretilmeden 422. Rol: ADMIN, MANAGEMENT, CONTENT; her indirme `CATALOG_SKU_EXPORT` olarak denetlenir. Ürün düzeyindeki eski dışa aktarma (5000 ürün) korunur.
- **Kayıtlı filtreler (V41):** personel başına adlandırılmış filtre (en çok 50); ADMIN paylaşabilir, paylaşılanı yalnız ADMIN değiştirir/siler; sürüm kontrollü; oluşturma/güncelleme/silme `staff_audit_events` kaydına yazılır.
- **Zorunlu kategori özellikleri (V41):** `/katalog-sagligi` altında ADMIN/MANAGEMENT kategoriye zorunlu özellik tanımlar; alt kategoriler devralır; değer ürün özelliği ya da varyant seçeneği olarak karşılanabilir. Filtre `MISSING_REQUIRED_ATTRIBUTE` ("Zorunlu özellik eksik") ve katalog sağlığı kuralı vardır. Yalnız uyarıdır; kaydı, yayını veya senkronu engellemez.
- **Ölçüm (yerel PostgreSQL 16, sentetik 100k ürün / 120k SKU, EXPLAIN ANALYZE):** SKU listesi toplamı ~65 ms, ilk sayfa ~3 ms, 119000 ofset ~60 ms, keyset ~1 ms; ürün listesi toplamı eski tam sorguyla ~1 s (kalite kontrolü yoksa artık hafif sorgu kullanılır). Zorunlu özellik kuralı 40 kategoride tanımlıyken ürün listesi toplamı ~1,8 s; kural yokken ek maliyet yoktur. Gerçek üretim verisi ve Türkçe I/İ locale doğrulaması yapılmadı; trigram indeks veya asenkron dışa aktarma gerekirse sonraki iştir.

## 6. tur: sipariş birim snapshot'ı, içe aktarmada birim sütunları, arka plan SKU dışa aktarma (V42)

- **Sipariş satırı birim snapshot'ı:** `commerce_order_lines.sale_unit` ve `package_quantity` sipariş oluşturulurken SKU'dan kopyalanır (aynı işlemde, `OrderRepository.insertLine`). Sonradan SKU birimi değişse de sipariş satırı değişmez; veritabanı tetikleyicisi bu iki sütunun her türlü güncellemesini reddeder. **V42 öncesi siparişlerde iki sütun da NULL'dır ve anlamı "birim kaydedilmemişti, bilinmiyor"dur**; bilerek `catalog_skus`'tan geri doldurulmadı, çünkü SKU o günden beri düzenlenmiş olabilir ve tahmin gerçek gibi görünürdü. Gösterim: müşteri sipariş detayı ("SKU … · 2 adet · 12'li kutu"), panel sipariş detayı (adet hücresi), ERP aktarım ve fatura sağlayıcı yükünün satırlarında `saleUnit`/`packageQuantity` (yalnız alan eklendi; mevcut alanların anlamı değişmedi; NULL ise null). `unit_gross`/`quantity` hesabı değişmedi: fiyat birim başına, adet satılan birim sayısıdır.
- **İçe aktarma (CSV/XLSX):** şablona isteğe bağlı `saleUnit` ve `packageQuantity` sütunları eklendi (12 sütun). Eski 10 sütunlu dosyalar çalışmaya devam eder (boş). Kurallar varyant düzenleyicisiyle aynıdır (`SaleUnit`, `BarcodePackageGuard`): kapalı birim kümesi, yalnız KUTU/PAKET/KOLI için adet > 1, pakete geçerken adet zorunlu, aynı barkod iki farklı paket içeriğine bağlanamaz. **Boş = mevcut SKU'da değişmez, yeni SKU'da ADET ve 1.** Önizleme eski → yeni birim ve adedi gösterir; hata varsa tüm aktarım uygulanmaz.
- **Arka plan SKU dışa aktarma:** `GET /catalog/skus/export` artık yalnız `catalog.export.sync-max-skus` (varsayılan **20000**) SKU'ya kadar istek içinde akıtır; üstünde dosya üretmeden 409 döner. Daha büyük sonuçlar için `POST /catalog/skus/export-jobs` (CSRF; ADMIN/MANAGEMENT/CONTENT) kalıcı iş açar (`catalog_export_jobs`, dosya baytları `catalog_export_files`). İşçi (`CatalogExportJobWorker`, `CATALOG_EXPORT_WORKER_ENABLED`, varsayılan açık) `FOR UPDATE SKIP LOCKED` ve kira ile alır, tek REPEATABLE READ snapshot'tan akıtır, 2000 satırda bir ilerleme ve kira yeniler; kira kaybeden işçi dosyayı kaydedemez. En çok 3 deneme (üçüncüden sonra yarıda kesilen iş FAILED). Dosya sınırı `catalog.export.async.max-file-bytes` (varsayılan 50 MB), aşılırsa iş açık mesajla FAILED olur ve hiçbir bayt saklanmaz. Dosya `catalog.export.async.retention-hours` (varsayılan 24 saat) sonra EXPIRED olur, indirme 410 verir ve işçi baytları siler; iş satırları 30 gün sonra silinir. Toplam sınır (`catalog.export.max-skus`) istekte hemen 422 verir. Kişi başı en çok 2 aktif iş (429); aynı kişinin aynı biçim+filtredeki aktif işi tekrar açılmaz. İş yalnız sahibine (ve ADMIN'e) görünür, başkası 404 alır. İstek `CATALOG_SKU_EXPORT_JOB_REQUEST`, her indirme `CATALOG_SKU_EXPORT` (`mode`: SYNC veya ASYNC) olarak denetlenir. Dosyayı üreten yazıcı senkron yolla aynıdır (metin SKU/barkod, formül korumalı). Panelde (Ürünler ve Kod incelemesi) düğme önce doğrudan indirmeyi dener; 409 gelirse iş açar ve "Arka plan dışa aktarmaları" bölümü ilerlemeyi (3 sn yoklama), hazır dosya bağlantısını ve saklama süresini gösterir.
- **Sınırlar:** dosya veritabanında (bytea) tutulur; çok büyük/çok sık dışa aktarma için nesne depolamaya (S3/CDN) geçiş sonraki iştir. Süre ve boyut eşikleri yer tutucudur; üretim hacmiyle ölçülmedi.
- **Dışa aktarma sütunları (7. tur):** SKU dışa aktarma (doğrudan ve arka plan dosyası) artık `Birim (ERP)` (eski "Birim", ERP metni), `Satış birimi` (Adet, Kutu, Paket, Koli, Gram, Kilogram, Litre, Metre) ve `Paket adedi` sütunlarını taşır (22 sütun). Bu dosya bir raporlama çıktısıdır ve içe aktarma şablonuyla **aynı başlıklara sahip değildir**; geri yükleme için içe aktarma şablonu (`saleUnit`, `packageQuantity`) kullanılır. Panelde marka araması için `GET /api/v1/admin/catalog/brands?q=` eklendi.
