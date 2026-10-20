# Tek satıcılı B2C mağaza

Marka adı geçici olarak yapılandırılabilir varsayılan **Örnek Mağaza**'dır (kullanıcı kararı, 20 Ekim 2026; gerçek ad sonra verilecek). Ad tek yerden değişir: arayüzde `STORE_BRAND_NAME` / `NEXT_PUBLIC_STORE_BRAND_NAME` (`packages/ui/src/brand.ts`), Java tarafında `store.brand-name` (`STORE_BRAND_NAME`). Ayrıntı: [Ortam değişkenleri](docs/development/ORTAM_DEGISKENLERI.md).

Şirketin kendi ürünlerini sattığı tek satıcılı B2C mağaza ve personel yönetim sistemi. React / TypeScript / Next.js ön yüz, Java / Spring Boot ticaret API'si.

27 Eylül 2026 kararıyla eski Laravel/Livewire B2B uygulaması, cari hesap ekranları ve PHP dağıtımı repodan kaldırıldı. Önceki sürümler Git geçmişinde bulunur. Repo adı tarihsel nedenlerle korunmuştur.

## Çalışma alanları

| Dizin | Sorumluluk |
|---|---|
| `apps/storefront` | Müşteri mağazası, hesap, sepet ve checkout |
| `apps/admin` | Personel yönetim paneli |
| `services/commerce-api` | Katalog, fiyat, stok, sipariş, ödeme ve entegrasyonlar |
| `packages/ui` | Ortak React bileşenleri ve yapılandırılabilir marka (ad, baş harfler, işaret) |
| `contracts/openapi` | API sözleşmesi ve TypeScript tip üretimi |
| `infra` | Yerel PostgreSQL, Redis ve Elasticsearch |

## Bilgisayara çekme ve dallar

Güncel bütünleşmiş kod `main` dalındadır. [Kayıpsız çekme ve dal çalışma akışı](docs/development/GIT_CALISMA_AKISI.md), yeni klonlama, mevcut kopya ve ayrışmış yerel commit durumlarını açıklar. `main`e birleştirme canlı yayın izni değildir; kullanıcı açıkça istemeden deployment yapılmaz.

## Bilgisayarda açma

Bilgisayarda **Docker Desktop** kurulu ve açık olsun (Linux: Docker Engine + Compose). Node.js, Java veya PostgreSQL ayrıca kurman gerekmez. Repo ZIP olarak indirilmişse önce klasöre çıkart.

- **Windows:** `baslat.cmd` dosyasına çift tıkla.
- **macOS / Linux:** proje klasöründe `bash baslat.sh` çalıştır.

İlk açılış uygulamayı derler ve internetten bağımlılıkları indirir. Sonraki açılışlar bilgisayardaki hazır uygulamayı kullanır. Hazır olduğunda:

| Açılacak yer | Adres |
|---|---|
| Mağaza | http://localhost:3000 |
| Yönetim paneli | http://localhost:3001 |
| Yönetici giriş bilgileri | Proje klasöründeki `.local/YONETICI.txt` |

Parola ilk kurulumda rastgele oluşturulur. 28 örnek ürün gelir; panelden kendi ürünlerini ve fotoğraflarını ekleyebilirsin. Durdurup açınca veriler korunur. Müşteri hesabı denemesinde `deneme@example.test` gibi bir adres kullanılır. Gerçek ödeme, e-posta, Netsis ve kargo servisi bağlanmaz.

Durdurma: Windows `baslat.cmd durdur`; macOS/Linux `bash baslat.sh durdur`. GitHub'dan yeni kod çektikten sonra `baslat.cmd guncelle` / `bash baslat.sh guncelle` uygulamayı yeniden derler ve mevcut veriyi kullanır.

[Adım adım yerel kullanım ve sorun giderme](docs/development/YEREL_KULLANIM.md). Bu kurulum yalnız bilgisayarda çalışır; canlı yayın yapmaz.

[Ortam değişkenleri ve canlıda açık olması gereken worker'lar](docs/development/ORTAM_DEGISKENLERI.md).

## Kaynak kodla yerel geliştirme

Gereksinimler: Node.js sürümü uygulamaların `.nvmrc` dosyalarında, JDK 25, Docker Compose. Maven Wrapper repoda bulunur. Komutlar repo kökünden çalıştırılır.

```bash
npm run setup
docker compose -f infra/compose.dev.yml up -d
cp apps/storefront/.env.example apps/storefront/.env.local
cp apps/admin/.env.example apps/admin/.env.local
```

Ayrı terminallerde:

```bash
npm run dev:api
npm run dev:storefront
npm run dev:admin
```

Mağaza http://localhost:3000, panel http://localhost:3001, API http://localhost:8081. API sağlık adresi `/actuator/health`.

API ortam değişkenleri [application.yml](services/commerce-api/src/main/resources/application.yml) içinde tanımlıdır ve API prosesine verilmelidir; kökte otomatik okunan bir `.env` dosyası yoktur. Yerel HTTP hesap/sepet denemelerinde `ACCOUNT_COOKIE_SECURE=false`, `ACCOUNT_SESSION_COOKIE_NAME=29harf_session`, `CART_COOKIE_SECURE=false`, `CART_COOKIE_NAME=29harf_cart`; panelde `STAFF_COOKIE_SECURE=false`, `STAFF_SESSION_COOKIE_NAME=29harf_staff` kullanılır. Bunlar yalnız yerel HTTP içindir; production HTTPS güvenli cookie varsayılanlarını kullanır.

Netsis bağlantısı varsayılan kapalıdır. Boş veritabanında ürün görünmemesi normaldir. Yalnız görsel geliştirme için storefront `.env.local` içinde `STOREFRONT_CATALOG_SOURCE=fixture` seçilebilir; bu mod gerçek satış kabulü değildir. Gerçek e-posta, ödeme, Netsis ve kargo erişimleri ayrıca yapılandırılıp doğrulanmalıdır.

## Doğrulama

```bash
npm run typecheck
npm run build
npm run verify:api
npm run test:ui
```

API entegrasyon testleri Docker/Testcontainers kullanır. Browser testleri için `cd apps/storefront && npx playwright install --with-deps chromium` gerekir. `.github/workflows/platform-ci.yml` mağaza, panel, API sözleşmesi, Java/PostgreSQL testleri ve DB → API → browser akışını doğrular.

## Dağıtım

Üç ayrı servis dağıtılır; her Docker build için bağlam repo köküdür:

```bash
docker build -f apps/storefront/Dockerfile -t 29harf-storefront .
docker build -f apps/admin/Dockerfile -t 29harf-admin .
docker build -f services/commerce-api/Dockerfile -t 29harf-commerce-api .
```

Platformda her servis için ilgili Dockerfile yolu açıkça seçilmelidir. Storefront ve admin sunucularının `COMMERCE_API_BASE_URL` değeri Java API adresini göstermelidir. Kök Dockerfile ve PHP servisi bulunmaz. Bu repo temizliği çalışan sunucularda veya veritabanlarında silme işlemi yapmaz.

## Ürün ve geliştirme planı

- [Geliştirici başlangıcı](docs/gpt-5.6/README.md)
- [Yol haritası](docs/gpt-5.6/YOL_HARITASI.md)
- [Görevler](docs/gpt-5.6/GOREVLER.md)
- [İlerleme ve doğrulama kayıtları](docs/gpt-5.6/ILERLEME.md)
- [Netsis entegrasyonu](docs/gpt-5.6/NETSIS_ENTEGRASYON.md)

Cari ekstre, bayi girişi ve çok satıcılı pazaryeri bu ürünün kapsamında değildir. Netsis'in sipariş muhasebeleştirmesi için ihtiyaç duyabileceği ERP müşteri eşlemesi ayrı entegrasyon konusudur.
