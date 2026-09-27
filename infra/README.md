# Infrastructure

Yeni React/Java uygulamasının yerel ve ortama özgü altyapı tanımları.

## Yerel PostgreSQL

```bash
docker compose -f infra/compose.dev.yml up -d
docker compose -f infra/compose.dev.yml ps
docker compose -f infra/compose.dev.yml down
```

Yerel geliştirme kimlik bilgileri yalnız disposable dev veritabanı içindir. Production secret'ları repoya yazılmaz. Uygulama servislerinin Dockerfile yolları ve build bağlamı [kök rehberde](../README.md) açıklanır. Bu compose yalnız altyapı servislerini başlatır.
