# Commerce API

Java/Spring Boot ticaret motoru. Kullanıcıya görünen marka adı `store.brand-name` (env `STORE_BRAND_NAME`, varsayılan "Örnek Mağaza") ayarından gelir.

## Gereksinimler

- JDK 25
- Projeyle birlikte gelen Maven Wrapper 3.3.4 / Maven 3.9.16
- Yerel çalışma için PostgreSQL; `infra/compose.dev.yml` kullanılabilir

## Komutlar

```bash
docker compose -f infra/compose.dev.yml up -d
./services/commerce-api/mvnw -f services/commerce-api/pom.xml verify
./services/commerce-api/mvnw -f services/commerce-api/pom.xml spring-boot:run
```

API: http://localhost:8081  
Health: http://localhost:8081/actuator/health  
Platform bilgisi: http://localhost:8081/api/v1/system/info

Katalog, hesap, fiyatlama, sepet, sipariş, ödeme, Netsis adapter'ları, kalıcı işler ve backend yetkilendirmesi burada uygulanır. Finansal hesaplarda `BigDecimal` kullanılır.

## Testler: ortak PostgreSQL

Entegrasyon testleri (`*IntegrationTests`) tek bir PostgreSQL sunucusunu paylaşır; sınıf başına konteyner
başlatılmaz.

- `src/test/.../testsupport/SharedPostgres`, ilk Spring bağlamı yüklenirken JVM başına **bir** `postgres:18.6-alpine`
  Testcontainers konteyneri başlatır (kapatmayı Ryuk yapar). Flyway şemayı bir kez bir şablon veritabanına kurar.
- `SharedPostgresContextCustomizerFactory` (`META-INF/spring.factories`) her Spring bağlamına bu şablondan
  `create database ... template ...` ile klonlanmış kendi veritabanını verir (`spring.datasource.*`). Böylece her
  bağlam, eskiden her sınıfın aldığı taze konteynerle aynı durumdan (tam migrate edilmiş, boş) başlar; Flyway
  yalnızca doğrular ve hiçbir sınıf başka sınıfın satırlarını görmez, sıralama önemli değildir. Test sınıflarına
  PostgreSQL için `@Container`/`@ServiceConnection` alanı yazılmaz.
- Aynı yapılandırmaya sahip sınıflar tek bir önbellekli bağlamı (ve veritabanını) paylaşır; bu sınıflar bağlı
  oldukları tabloları `@BeforeEach` içinde kendileri temizler.
- Redis ve Elasticsearch isteyen iki sınıf kendi `GenericContainer` alanlarını korur (Docker gerekir).
- `src/test/resources/spring.properties` bağlam önbelleğini `spring.test.context.cache.maxSize=3` ile sınırlar; eski
  bağlamlar (ve bağlantı havuzları) hızla kapanır. `src/test/resources/application.properties` varsayılan olarak
  açık olan arka plan işçilerini (rezervasyon süre dolumu, web-vitals saklama, onay süre dolumu) kapatır; bir test
  işçiyi yalnızca kendi `@DynamicPropertySource` değeriyle açar.

### Docker olmadan çalıştırma

`TEST_EXTERNAL_POSTGRES_URL` ortam değişkeni (veya `-Dtest.external.postgres.url=...`) tanımlıysa konteyner
başlatılmaz ve bu sunucu kullanılır. Kullanıcı/parola için `TEST_EXTERNAL_POSTGRES_USERNAME` ve
`TEST_EXTERNAL_POSTGRES_PASSWORD` (varsayılan `commerce`/`commerce`). Veritabanı **atılabilir** olmalıdır; testler
içine yazar; rolün `CREATEDB` yetkisi olmalıdır (şablon ve bağlam veritabanları `harf_tpl_*`/`harf_t_*` adıyla
oluşturulur ve JVM kapanırken silinir). CI bu değişkeni tanımlamaz, Testcontainers kullanır.

```bash
TEST_EXTERNAL_POSTGRES_URL=jdbc:postgresql://127.0.0.1:5432/commerce \
  ./services/commerce-api/mvnw -f services/commerce-api/pom.xml test \
  '-Dtest=!PublicCatalogApiCacheIntegrationTests,!ElasticsearchSearchIntegrationTests'
```

Son iki sınıf Redis/Elasticsearch konteyneri istediği için Docker olmadan hariç tutulur.
