# Canlı gösterim kontrol listesi — bilgisayar ve Railway

Hazırlık: 15 Ekim 2026. Gösterim kullanıcının açık talimatıyla yapılır; bu belge talimat beklenirken hazırlanmıştır. `main`e birleştirme canlı yayın değildir; Railway servisleri `watchPatterns=/__manual_release_only__/**` ile otomatik yayından korunur.

Her iki ortam da demo/önizleme modudur: gerçek ödeme, Netsis, kargo, e-fatura ve e-posta sağlayıcısı bağlı değildir. Ödeme demo sağlayıcıyla, e-postalar geliştirme posta kutusuyla gösterilir.

## A. Bilgisayarda (Docker Desktop)

1. Docker Desktop açık olsun.
2. Güncel kodu çek: `git checkout main && git pull` (ZIP ile çalışıyorsan yeni ZIP'i indir).
3. Windows: `baslat.cmd guncelle` — macOS/Linux: `bash baslat.sh guncelle`. İlk kurulumsa `baslat.cmd` / `bash baslat.sh` yeterli.
4. Hazır olunca:
   - Mağaza: http://localhost:3000
   - Yönetim paneli: http://localhost:3001
   - Yönetici giriş bilgisi: `.local/YONETICI.txt`
5. Durdurma: `baslat.cmd durdur` / `bash baslat.sh durdur`. Veriler korunur.

Sorun olursa: [YEREL_KULLANIM.md](../development/YEREL_KULLANIM.md). CI'daki `local-stack` işi bu kurulumu her turda baştan doğrular.

## B. Railway (`29harf-b2c-test` projesi, `production` ortamı)

> **16 Ekim 2026 — Railway KAPALI.** Kullanıcı talimatıyla tüm servisler (`storefront`, `admin`, `commerce-api`, `redis`, `Postgres`) kapalı tutulur ve kullanıcı açıkça "aç" diyene kadar açılmaz. Otomatik yayın yoktur: üç uygulama servisinde `watchPatterns=/__manual_release_only__/**`, GitHub Actions'ta Railway yayın adımı yok, `redis`/`Postgres` imaj servisleridir. Çalışan yayınlar dashboard'da her servisin aktif yayını → ⋮ → **Remove** ile durdurulur (volume ve veri korunur). Aşağıdaki adımlar yalnız kullanıcı yeniden açma talimatı verdiğinde uygulanır.

Mevcut durum (15 Ekim 2026, salt okunur kontrol): `storefront`, `admin`, `commerce-api` 29 Eylül yayınında ve uykuda (`sleepApplication`); `Postgres` (volume'lu) ve `redis` çalışıyor. Adresler:

| Servis | Adres |
|---|---|
| Mağaza | https://storefront-production-136e.up.railway.app |
| Yönetim paneli | https://admin-production-a6e1.up.railway.app |
| API | https://commerce-api-production-1cc0.up.railway.app |

Gösterim talimatı gelince yapılacaklar (sıra önemli):

1. **Yedek:** Postgres volume'unun anlık görüntüsünü al (Railway yedek/snapshot). V9→V50 arası migration'lar mevcut veriyi koruyacak şekilde yazıldı; yine de önce yedek.
2. **Migration provası (isteğe bağlı, önerilir):** yedekten `scripts/release/migration-dry-run.sh` ile yerelde V50'ye kadar uygulayıp tablo sayılarını karşılaştır.
3. **Değişkenler** (yalnız adlar listelenmiştir, değerler yazılmaz):
   - `commerce-api`: mevcut `ACCOUNT_PREVIEW_MODE`, `ACCOUNT_EXPOSE_TEST_TOKENS`, `PREVIEW_CATALOG_SEED` demo için uygundur; `SPRING_PROFILES_ACTIVE` tanımlı değildir (üretim profiliyle test token'ı açmak açılışı engeller). Geliştirme posta kutusu için `MAIL_PROVIDER=dev-mailbox`; demo ödeme için `PAYMENT_PROVIDER=fake` (yalnız `ACCOUNT_PREVIEW_MODE=true` iken ve üretim profili dışında açılır; webhook sırrı da gerekir, bkz. ORTAM_DEGISKENLERI). `ACCOUNT_MAIL_ENABLED=true` iken Spring mail sağlık kontrolü de açılır; `dev-mailbox` ile SMTP sunucusu olmadığından `/actuator/health` DOWN (503) döner ve Railway yayını "Healthcheck failed" ile düşer — demo için `MANAGEMENT_HEALTH_MAIL_ENABLED=false` verilmelidir (16 Ekim 2026'da yaşandı). İşçiler varsayılan kapalıdır; gösterim için gerekirse `NOTIFICATION_WORKER_ENABLED`, `CATALOG_EXPORT_WORKER_ENABLED` açılır.
   - `storefront`: `STOREFRONT_MAINTENANCE_MODE` **false** olmalı (true iken bakım sayfası). Ürün görselleri harici bir CDN/S3'ten geliyorsa `STOREFRONT_CSP_MEDIA_ORIGINS` verilmeli; aksi halde CSP görselleri engeller.
   - `admin`: harici görsel kaynağı varsa `ADMIN_CSP_MEDIA_ORIGINS`.
   - `LIVE_PAUSED` ve `ADMIN_PUBLIC_REVIEW` artık kodda okunmuyor; eski işaretlerdir.
4. **Yayın:** üç uygulama servisini aynı `main` commit'inden yayınla (önce `commerce-api`, sağlık kontrolü yeşil olunca `storefront` ve `admin`). Uyku ayarı gösterim süresince kapatılabilir, ilk istek gecikmesin.
5. **Doğrulama:** `STOREFRONT_URL=… ADMIN_URL=… API_URL=… bash scripts/release/smoke.sh` — tüm kontroller geçmeli (sağlık, sayfalar, CSP ve güvenlik başlıkları, katalogda B2B fiyat alanı sızıntısı yok, panel giriş sayfası).
6. **Geri dönüş:** smoke başarısızsa önceki yayın kimlikleri (29 Eylül) ile geri al; veritabanı yedeği 1. adımdan.

## C. Gösterim akışı önerisi (iki ortamda aynı)

1. Mağaza ana sayfa → kategori → filtre → ürün (varyant, "12'li kutu" birimi, yorumlar, birlikte alınanlar).
2. Sepet → otomatik kampanya ve kupon → ödeme (demo sağlayıcı) → sipariş.
3. Hesabım: siparişler, kargo zaman çizelgesi, değerlendirmeler, fiyat/stok alarmları, oturumlar.
4. Panel: sipariş → depo toplama → barkod etiketi → kargo; iade ve onay; otomatik kampanyalar; raporlar; `/performans`; personel iki adımlı doğrulama (`/guvenlik`).
