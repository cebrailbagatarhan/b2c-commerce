# Infrastructure

React/Java uygulamasının yerel geliştirme altyapısıdır; üretim dağıtım şablonu değildir. Gerçek satış açılışı için [veritabanı ve yayın runbook'u](../docs/gpt-5.6/N21_CANLI_VERITABANI.md) zorunlu kabul kanıtlarını listeler.

**Mağaza ve paneli bilgisayarda kullanmak için:** kökteki `baslat.cmd` veya `bash baslat.sh`, [compose.local.yml](../compose.local.yml) ile tüm uygulamayı açar. [Yerel kullanım rehberi](../docs/development/YEREL_KULLANIM.md). Aşağıdaki `compose.dev.yml` yalnız kaynak kod geliştirenler için altyapıyı açar; iki ortamın veritabanı volume'ları ayrıdır.

## Yeni, boş geliştirme ortamı

```bash
docker compose -f infra/compose.dev.yml up -d
docker compose -f infra/compose.dev.yml ps
docker compose -f infra/compose.dev.yml down
```

PostgreSQL 18 için kalıcı volume `/var/lib/postgresql` konumuna bağlanır; varsayılan PGDATA `/var/lib/postgresql/18/docker` olur. `commerce_postgres18` yeni volume adıdır. PostgreSQL, Redis ve Elasticsearch portları yalnız `127.0.0.1` üzerinde yayınlanır. Örnek `commerce` parolası, şifresiz Redis/Elasticsearch ve geçici cache yalnız yerel geliştirme içindir.

## Daha önce bu compose ile veri oluşturduysan

**Mevcut PostgreSQL container'ını yeniden oluşturma veya silme; önce yedek al ve ayrı ortamda geri yükle.** Eski dosya PostgreSQL 18'i `/var/lib/postgresql/data` yoluna bağladığı için gerçek PGDATA anonim bir volume'da kalmış olabilir. Yeni volume adı eski veriyi otomatik taşımaz. Bu değişiklik kendi başına veri geçişi değildir.

1. Çalışan container üzerinde `SHOW data_directory` sonucunu al. Container ID ve yalnız `.Mounts` alanını `docker inspect` ile kaydet; ortam değişkenlerini/parolaları paylaşma. Eski named/anonymous volume'ları koru.
2. Uygulama yazımlarını durdur; çalışan eski DB'den `pg_dump --format=custom` al. Ayrı, güvenli konumda sakla. Yedek dosyasını repoya koyma.
3. Farklı Compose proje adı ve farklı host portu olan, yeni ve boş PostgreSQL 18 test ortamında geri yükle. Eski projeyi aynı portta yeniden başlatma. [Runbook'taki](../docs/gpt-5.6/N21_CANLI_VERITABANI.md) sayım, tutar, Flyway ve restart kontrollerini tamamla.
4. Test başarılıysa uygulamanın bağlantısını doğrulanmış yeni ortama geçir. İlk açılışta boş katalog/hesap görülürse yeni veri yazmadan dur; eski volume'u silme veya yeni volume'un üzerine kopyalama.
5. Eski container/volume temizliğini, doğrulanmış yedek ve işletmenin saklama süresi sonrasında ayrı işlem olarak planla. `down -v`, `volume prune` ve dosya sistemi üzerinde canlı PGDATA kopyalama bu geçişin adımı değildir.

CI'daki `postgres-persistence` işi yalnız kendine ait geçici projede kayıt ekler, container'ı yeniden oluşturur, yedeği ayrı DB'ye yükler ve kaydı/tutarı karşılaştırır. Bu, üretim sağlayıcısının volume/backup ayarlarını veya gerçek işletme verisinin restore'unu doğrulamaz.

Prometheus alarm kuralları, birim testleri ve yerel Prometheus/Alertmanager profili [infra/observability](observability/README.md) altındadır (eşikler yer tutucudur).

Servis Dockerfile yolları ve repo kökü build bağlamı [kök rehberde](../README.md) açıklanır. Compose yalnız altyapı servislerini başlatır.
