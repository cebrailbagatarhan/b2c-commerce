# N27 — Vitrin ve ürün fotoğrafı yönetimi

29 Eylül 2026. Kullanıcı N26 sonrasında kategori/vitrin düzenleyicisi ve gerçek ürün fotoğrafı yönetimini istedi. Başlangıç main: `dba7404733f78b1c4fbeec2ac29517aeeab040c4`. Canlı yayın açılmaz.

## Kullanım

- `/vitrin`: karşılama başlığı/metni/butonu, kategori fotoğrafı ve 0–100 odak noktası, öne alınan kategori sırası, beş ana sayfa bölümünün sırası ve dört adede kadar tanıtım kartı.
- Taslağı kaydetmek mağazayı değiştirmez. Mobil/masaüstü içerik önizlemesi kaydedilmemiş değişiklikleri de gösterir; ürün bölümleri katalogdan gelir. Kaydedilmiş taslak ayrı düğmeyle mağazaya uygulanır. Bu işlem uygulama deployment'ı değildir.
- Önizlemede varsayılan yerel kategori fotoğrafları yerine açıklayıcı yer tutucu gösterilir; yüklenen fotoğraf ve odak noktası birebir kullanılır. Bu tam mağaza/ödeme önizlemesi değildir.
- `/fotograflar`: en fazla 20 JPEG/PNG dosya seçilir; adın uzantısız kısmı tam SKU veya barkodla eşleştirilir. `SKU__1.jpg` / `SKU__2.jpg` aynı ürün için kullanılabilir. Baştaki sıfırlar korunur. Belirsiz barkodda personel ürün seçmeden yükleme yapılmaz.
- Yükleme mevcut üç fotoğraf alanının boş olanını kullanır; dolu alanı değiştirmez. Başarılı satır tekrar gönderilmez. Ağ hatasında aynı uploadKey ile yeniden deneme aynı medyayı döndürür. Hatalı satırlar sonuçlarıyla kalır.
- Kapak seçimi ve sağ/sol sıralama mevcut ID sırasını kontrol eder. Başka personel fotoğrafları değiştirdiyse 409 ve yenileme gerekir. Harici/S3 kaynaklı fotoğraflar korunur; bunlarla karışık sıralama 409 verir. Tekli değiştirme/silme ve eksik fotoğraf filtresi mevcut Ürünler sayfasındadır.

## Teknik ve veri sınırları

Java iş kuralları, ADMIN/MANAGEMENT/CONTENT rolü, personel cookie ve CSRF korunur. V15 yalnız additive vitrin tabloları, yükleme UUID alanı ve atomik fotoğraf sıralaması için deferrable unique kısıtı ekler; V1–V14 değişmez. Ürün başına kilit upload/append/delete/reorder işlemlerini sıralar. Mevcut fiyat, stok ve Netsis sahipliği değişmez.

Vitrin tek DB satırında version + draft/published JSONB snapshot tutar. Yayın yalnız kaydedilmiş version içindir, güncel olmayan personel değişikliği ezemez. Taslak görseli yetkili admin üzerinden okunur; public görsel endpoint yalnız halen yayınlanmış belgede referansı olan ID'yi döndürür. Eski/yayın dışı görseller public'te 404. JSON ve görüntü yanıtları no-store. Üç uygulama Railway otomatik yayın duraklatması korunur.

Görsel doğrulaması JPEG/PNG okunabilir içerik, 10 MB giriş, en fazla 40 MP / 16000 px kenar; çıktı en fazla 1600 px JPEG. Katalogdaki mevcut optimizasyon tekrar kullanılır. Görseller mevcut ürün medya yaklaşımı gibi PostgreSQL bytea içinde tutulur. Büyük arşivde S3/CDN taşıması ayrı iştir; N04 adapter'ı hazır olsa da bu teslimde gerçek S3 erişimi bağlanmaz. Taslaktan çıkarılmış görseller fiziksel olarak silinmez; veri kaybını önler, saklama/çöp temizleme politikası sonraki iştir.

Mağaza yalnız published belgeyi okur. Belge yok veya vitrin API erişilemiyorsa N26 varsayılan görünüm devam eder. Kategori görseli ürün SKU fotoğrafı yerine kullanılmaz. Şirketin mavi-mor kimliği korunur. HTML veya dış URL girişi yok; yalnız belirli mağaza içi yollar kabul edilir. Kategori görsel kaydı için kategori varlığı backend'de kontrol edilir.

### 1 Ekim — bağlantı hedefi kontrolü

Karşılama butonu ve tanıtım kartı bağlantıları kaydetme ve mağazaya uygulama sırasında public görünürlük kurallarıyla doğrulanır. Ürün aktif, yayın tarihi gelmiş ve en az bir aktif/kamu fiyatlı SKU'ya sahip olmalı; stok sıfır olabilir. Kategori public kategori listesinde bulunmalı. Koleksiyon public detay endpoint'iyle aynı durum, yedi günlük Yakında penceresi, süre ve kupon kullanılabilirliği koşullarına uymalıdır. Sabit mağaza/arama/fırsatlar bağlantıları korunur.

Hedef kayıttan sonra yayından kalkarsa mağazaya uygulama 400 ile reddedilir; taslak, version ve önceki published snapshot değişmez. Mesaj hedef yolu gösterir, panel düzenlemeleri korur ve düzeltilip yeniden denenebilir. Public katalog cache'i bu kontrolde kullanılmaz. Kontrol anından sonra ürün/kampanya durumunun değişmesi veya zamanın ilerlemesi mevcut vitrin snapshot'ını otomatik güncellemez; zamanlanmış link izleme bu teslimin kapsamında değildir.

## Doğrulama

1 Ekim doğrulaması: kod `f2884ba3b2ec2d6047189de7ebd1ca0c991b9bc7`, [Platform CI 36833661305](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36833661305) altı iş başarılı. Java 80 test (13 vitrin/medya testi; sıfır hata/atlama), admin 41, storefront 20 ve gerçek DB→API→mağaza 6 tarayıcı testi geçti. Kontroller taslak izolasyonu/yayın/sürüm çakışması, rol+CSRF, geçersiz içerik, tam/çoklu kod eşleşmesi, idempotent yükleme, dolu slot koruması, atomik kapak/projection sırası ve yeni bağlantı görünürlüğünü kapsar. 320/1440 px admin hata/düzeltme, kaydet/önizle/yayın/409 ve yükleme/eşleşme/kapak akışları; 390/1440 px gerçek DB→API→mağaza özel görsel/yayın ve ürün fotoğrafı zinciri başarılıdır. Yeni 320/1440 px bağlantı hata ekranları görsel olarak incelendi. Son kanıt commit'i yalnız dokümantasyondur.

Yerel native TypeScript aracı `/proc/self/exe` bulunmadığı için çalışmadı; bu başarısız deneme başarı sayılmaz. Derleme ve tarayıcı kabulü GitHub Actions üzerinde aynı commit ile yürütülür. Gerçek dış sağlayıcı veya üretim veritabanı işlemi yapılmaz.

## Sonraki işler

Gerçek ürün ve şirket fotoğraflarını yükleme, görsel arşivi/S3 taşıması ve saklama politikası; gerekirse ayrı masaüstü/mobil fotoğraf, zamanlanmış vitrin yayını ve geçmiş yayına dönüş. Arama iyileştirme, stok bildirimi ve dönüşüm analizi bu teslimin kapsamı değildir. Gerçek ödeme/kargo/e-fatura satış kapıları bağımsız olarak tamamlanmalıdır.
