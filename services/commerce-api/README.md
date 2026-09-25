# Commerce API

29 Harf AVM Java/Spring Boot ticaret motoru.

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
