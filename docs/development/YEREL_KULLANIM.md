# Bilgisayarda Railway olmadan kullanım

Bu kurulum mağaza, yönetim paneli, Java API ve PostgreSQL'i birlikte çalıştırır. Railway hesabı, Railway CLI, bulut veritabanı veya canlı ortam parolası istemez. Bilgisayara ayrıca Node.js, Java ya da PostgreSQL kurulmaz.

## İlk açılış

1. [Docker Desktop](https://docs.docker.com/get-started/get-docker/) kur ve aç. Windows'ta Linux containers kullanılmalı; Docker'ın istediği WSL 2 kurulumu/yeniden başlatma tamamlanmalı. Linux'ta Docker Engine ve Compose eklentisi de kullanılabilir.
2. GitHub'daki güncel `main` kodunu bilgisayara indir. ZIP indirdiysen **önce klasöre çıkart**. Mevcut yerel değişikliklerin varsa [kayıpsız Git rehberini](GIT_CALISMA_AKISI.md) izle.
3. Windows'ta klasördeki **`baslat.cmd`** dosyasına çift tıkla. macOS/Linux'ta o klasörde terminal açıp **`bash baslat.sh`** çalıştır.
4. İlk kurulumun bitmesini bekle. Docker imajları ve bağımlılıklar indirilir; hız bilgisayara ve bağlantıya bağlıdır. Uygulamalar hazır olmadan başarı mesajı gösterilmez.
5. Mağaza: **http://localhost:3000**. Panel: **http://localhost:3001**. Panel giriş bilgileri proje içindeki **`.local/YONETICI.txt`** dosyasındadır.

İlk kurulum 28 sentetik ürün ekler. Bunlar gerçek Netsis stokları veya işletme verileri değildir. Panelden yeni manuel ürün, varyant ve fotoğraf ekleyebilirsin. Örnek ürünlerin ERP alanları mevcut kaynak sahipliği kurallarına tabidir; kendi fiyat/stok denemen için manuel ürün oluştur.

Müşteri hesabı denemesi için `deneme@example.test` gibi `@example.test` ile biten adres kullan. Yerel mod doğrulama bağlantısını uygulamada sağlayarak hesabı açar; gerçek e-posta göndermez. Katalog, arama, hesap, favoriler, sepet ve teslimat adımları gerçek yerel API/veritabanıyla çalışır. Gerçek ödeme tahsilatı, kargo gönderimi, Netsis ve e-fatura bağlantısı bu kurulumun parçası değildir.

## Günlük kullanım

Komutları proje klasöründe çalıştır. Başlatma dosyasını başka dizinden de çağırabilirsin; çalışma yolunu kendisi ayarlar.

| İşlem | Windows | macOS / Linux |
|---|---|---|
| Aç | `baslat.cmd` | `bash baslat.sh` |
| Kapat | `baslat.cmd durdur` | `bash baslat.sh durdur` |
| Yeni çekilen kodu derle | `baslat.cmd guncelle` | `bash baslat.sh guncelle` |
| Durumu gör | `baslat.cmd durum` | `bash baslat.sh durum` |
| Son hata kayıtlarını gör | `baslat.cmd gunluk` | `bash baslat.sh gunluk` |

Normal açılış hazır imajları kullanır; derlemeyi tekrarlamaz. İlk kurulum tamamlandıktan sonra yerel işlevler Railway bağlantısı olmadan çalışır. Yeni kod veya silinmiş Docker imajları için tekrar internet gerekir. Bilgisayarı yeniden açınca önce Docker'ı, ardından başlatma dosyasını aç.

## Veriler nerede kalır?

Ürünler, yüklenen fotoğraf/video, hesaplar ve sepetler Docker'ın `29harf-local_postgres` volume'unda saklanır. `durdur` container'ları kaldırır, volume'u korur. Başlangıç ürünleri yalnız bir kez yüklenir; tekrar açmak yerel düzenlemeleri ezmez. Yeni kodla açılışta mevcut Flyway migration'ları veritabanına uygulanır.

`.local` klasörü yalnız bu bilgisayarın rastgele oluşturulan parolalarını tutar; Git ve Docker build bağlamından hariçtir. Klasörü sakla ve paylaşma. Veritabanı varken `.local/.env` kaybolursa başlatıcı yeni parola üretip veriyi değiştirmek yerine durur; önce eski `.local` klasörünü geri koy.

**Docker verilerini sıfırlamak, volume'u silmek veya `down -v` çalıştırmak yerel verileri siler.** Başlatıcı bunları yapmaz. Bu bilgisayardaki kurulum canlı verinin yedeği değildir; canlıya veri aktarımı da yapmaz. Birden fazla repo kopyası aynı `29harf-local` projesini kullanır; aynı bilgisayarda tek kopyadan çalıştır.

## Bir şey açılmazsa

- **Docker bulunamadı / çalışmıyor:** Docker Desktop'ı aç, hazır olmasını bekle. Linux'ta Docker daemon ve kullanıcı erişimini kontrol et.
- **Linux containers uyarısı:** Docker Desktop menüsünden Linux containers seç.
- **Port kullanımda:** 3000, 3001 veya 8081 portunu kullanan eski geliştirme sunucusunu kapatıp yeniden başlat. Veritabanının 5432 portu bilgisayara açılmaz.
- **Derleme bellek hatası:** Docker'a daha fazla bellek ayır ve `guncelle` çalıştır. Başlatıcı üç uygulamayı sırayla derleyerek aynı anda oluşan yükü sınırlar.
- **İndirme hatası:** İlk kurulum internet gerektirir; bağlantıyı düzeltip tekrar başlat. Mevcut veriyi silmek gerekmez.
- **Parola dosyası kayıp:** Eski `.local` klasörünü geri yükle. Volume'u silerek çözmeye çalışma.
- **Sayfada eski kod:** GitHub'dan güncel kodu çektikten sonra `guncelle` çalıştır; yalnız `baslat` mevcut derlemeyi kullanır.

Canlı ortam için değişken listesi, worker kontrol listesi ve gözlemlenebilirlik ayarları: [Ortam değişkenleri](ORTAM_DEGISKENLERI.md).

## Teknik sınırlar

`compose.local.yml` dört servis başlatır; PostgreSQL hazır olunca API, API migration/başlangıç işi bitince mağaza ve panel açılır. Sağlık denetimleri [Docker Compose servis bağımlılıklarını](https://docs.docker.com/compose/how-tos/startup-order/) kullanır. Uygulama portları `127.0.0.1` üzerinde yayınlanır. Uzak Docker context'i kabul edilmez; bilgisayar dışına deployment yapılmaz.

Arama PostgreSQL yedeğini kullanır; Redis ve Elasticsearch kurulması gerekmez. Panelden yüklenen medya PostgreSQL'dedir; S3 hesabı gerektirmez. Mağaza görselleri aynı adres üzerinden sunulur, Docker içi servis adı tarayıcıya taşınmaz. HTTP için yalnız bu Compose dosyasında yerel cookie ayarları vardır; üretim HTTPS varsayılanları korunur.

Aynı tarayıcıda panel ve müşteri hesabı birlikte açık kalabilir. API istek türüne göre doğru oturumu seçer; birinden çıkış yapmak diğer oturumu sonlandırmaz.

Mevcut `Dockerfile.railway` dosyaları standart Docker dosyalarıdır; adlarında Railway geçmesi bir Railway bağlantısı veya hesabı gerektirmez. Aynı kod kullanılır, ikinci bir site kopyası oluşturulmaz. `infra/compose.dev.yml` ile daha önce oluşturulmuş veritabanı bu kurulumun ayrı volume'una otomatik taşınmaz.

## Doğrulama

`Local computer stack` CI işi temiz Docker imajlarıyla başlatmayı, localhost portlarını, gerçek personel girişini, ürün/fotoğraf eklemeyi, müşteri hesabını ve sepeti tarayıcıdan doğrular. Container'ları kaldırıp PowerShell başlatıcısıyla yeniden oluşturur; ürün, görsel, hesap, sepet ve örnek üründe yapılan değişikliğin korunduğunu kontrol eder. Kayıp parola dosyasında koruyucu duruş da sınanır. Windows PowerShell 5.1 sözdizimi ayrıca denetlenir; Docker Desktop üzerinde her Windows/macOS sürümünün kurulumu CI tarafından taklit edilmez.

Bu kabul gerçek ödeme/Netsis/kargo/e-posta entegrasyon kabulü değildir. Son CI sonucu ve commit [ilerleme kaydında](../gpt-5.6/ILERLEME.md) tutulur.
