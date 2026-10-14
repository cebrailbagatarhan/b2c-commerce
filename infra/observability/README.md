# Gözlemlenebilirlik: Prometheus alarm kuralları

`commerce-api` metriklerinden (`GET /actuator/prometheus`, Bearer `METRICS_TOKEN`) üretilen alarm kuralları. **Eşikler yer tutucudur;** işletmeyle ayarlanmadan gerçek satış açılışına taşınmaz. Her alarmın Türkçe müdahale bölümü [N21 runbook'unda](../../docs/gpt-5.6/N21_CANLI_VERITABANI.md#alarm-kuralları-ve-ilk-müdahale).

| Dosya | Amaç |
|---|---|
| `alerts.yml` | Alarm kuralları (kuyruk birikimi ve DEAD, belirsiz e-posta, ödeme uzlaştırma, katalog senkronu/anomali, HTTP 5xx ve gecikme, DB havuzu, JVM yığını) |
| `alerts.test.yml` | `promtool test rules` birim testleri (sentetik serilerle) |
| `prometheus.yml`, `alertmanager.yml` | Yerel deneme yapılandırması. Gerçek alıcı yoktur; üretimde sağlayıcıya göre kurulur |

Kurallar yalnız uygulamanın yayınladığı adları kullanır: `commerce_system_backlog{check,metric}`, `commerce_system_health_status{check}` (bkz. `SystemHealthMetrics.CATALOGUE`), `http_server_requests_seconds_*`, `hikaricp_connections_*`, `jvm_gc_*`. Yeni gauge eklerken katalog, birim test ve bu kurallar birlikte güncellenir.

## Doğrulama

```bash
# Sabit sürüm: Prometheus 3.5.5 (CI ile aynı), Alertmanager 0.28.1
promtool check rules infra/observability/alerts.yml
promtool test rules infra/observability/alerts.test.yml
promtool check config --syntax-only infra/observability/prometheus.yml
amtool check-config infra/observability/alertmanager.yml
```

CI'da `Platform CI` içindeki `observability-rules` işi aynı komutları sağlama toplamı doğrulanmış ikili dosyalarla çalıştırır. Bu, kuralların sözdizimini ve sentetik davranışını kanıtlar; gerçek bir Prometheus'un canlı API'yi okuduğunu veya bildirimin bir kişiye ulaştığını kanıtlamaz.

## Yerelde denemek (isteğe bağlı)

Varsayılan yerel başlatma Prometheus içermez. Denemek için en az 16 karakterlik bir token verip profili açın:

```bash
HARF_LOCAL_METRICS_TOKEN="$(openssl rand -hex 16)" \
  docker compose -f compose.local.yml --profile observability up -d
# Prometheus: http://127.0.0.1:9090   Alertmanager: http://127.0.0.1:9093
```

`HARF_LOCAL_METRICS_TOKEN` boşsa API metrik uç noktası 404 verir ve Prometheus hedefi "down" görünür (alarm `CommerceApiMetricsDown`). Token yalnız yerel deneme içindir; repoya yazılmaz.
