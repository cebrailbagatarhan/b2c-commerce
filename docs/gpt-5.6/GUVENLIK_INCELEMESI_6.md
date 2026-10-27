# Güvenlik incelemesi — 6. tur (2.–5. dalga kodu)

Kapsam: yorumlar, soru-cevap, saha web vitals alımı (kimliksiz), kargo ve ödeme webhook'ları, iade/onay, fatura belgesi indirme, geliştirme posta kutusu, katalog dışa aktarma ve kayıtlı filtreler, e-posta değişikliği ve geri alma, destek notları, personel uç noktaları, mağaza ve panel BFF yolları. Yöntem: her aday için somut bir saldırı yolu izlendi; yalnız doğrulanan bulgular düzeltildi ve test eklendi. BFF bulgusu çalışan bir mağaza sunucusuna karşı curl ile yeniden üretildi.

## Düzeltilen bulgular

| # | Bulgu | Risk | Düzeltme | Test |
|---|---|---|---|---|
| 1 | Mağazanın genel `/api/[...path]` proxy'si çözülmüş segmentleri kodlamadan birleştiriyordu: `/api/..%2f..%2factuator/health` API'ye `/actuator/health` olarak gitti (canlı doğrulandı). "BFF yalnız `/api/**` proxy'ler" varsayımı (ör. `MetricsAccessFilter` açıklaması) geçersizdi; ayrıca tarayıcının `Authorization` başlığı API'ye iletiliyordu. | Orta (yol sınırı aşımı; bugün erişilen uçlar korumalı, ama sonraki bir uç için açık kapı) | Tüm catch-all BFF'ler (mağaza genel/hesap/sepet/ödeme, panel) `upstreamPathSuffix` ile: `.`/`..`/boş/ayraç/kontrol karakteri içeren segment 404, kalanı `encodeURIComponent`. Genel proxy `Authorization` iletmez. | `apps/*/tests/upstream-path.test.mjs` (birim) |
| 2 | Genel mağaza proxy'si `/api/v1/admin/**` ve `/api/v1/operations/**`'i de iletiyordu: personel girişi ve personel API'si herkese açık mağaza alan adından erişilebilirdi (panel için konulan ağ kısıtını atlatır, giriş denemesi yüzeyini büyütür). | Orta–düşük | `isStaffOnlyApiPath` ile bu iki alan mağaza proxy'sinde 404. Webhook'lar (`payments`, `carriers`) etkilenmez. | `upstream-path.test.mjs` |
| 3 | Kimliksiz uç noktalar gövde boyutunu sınırlamıyordu: ödeme/kargo webhook'ları `byte[]` olarak tüm gövdeyi bellekte topluyor, giriş/kayıt JSON'u sınırsız okunuyordu. Tek büyük POST API belleğini tüketebilirdi. | Orta (kimliksiz DoS) | `RequestBodyLimitFilter` (varsayılan 2 MiB, `COMMERCE_MAX_BODY_BYTES`): bildirilen uzunluk aşılırsa 413, uzunluksuz (chunked) gövde okunurken sayılır; çok parçalı panel yüklemeleri muaf. Canlı: 3 MB login ve webhook 413. | `RequestBodyLimitFilterTests` (4 birim) |
| 4 | Personel parola sıfırlamasının onayında geçici parola **onaylayana** döner. MANAGEMENT onaylayıcı, ADMIN hesabının sıfırlamasını onaylarsa o hesabın parolasını öğrenir ve ADMIN'e yükselir (`approval.staff-actions-enabled=true` iken). | Orta (koşullu: özellik varsayılan kapalı ve bir ADMIN'in talebi gerekir) | `applyApprovedPasswordReset`: hedef ADMIN ise onaylayıcı da ADMIN olmalı; aksi 403, işlem geri alınır, talep beklemede kalır. MANAGEMENT diğer personelin sıfırlamasını onaylamaya devam eder. | `RefundIntegrationTests.managementCannotApproveTheResetOfAnAdminAccount...` (düzeltme olmadan başarısız, ardından geçti; yerelde PostgreSQL 16'ya yönlendirilmiş kopyayla) |
| 5 | `ACCOUNT_EXPOSE_TEST_TOKENS=true` doğrulama, parola sıfırlama, e-posta değişikliği ve geri alma token'larını yanıt gövdesinde döndürür (herhangi bir hesabın ele geçirilmesi); üretim profilinde engelleyen bir şey yoktu. | Düşük (yapılandırma hatası; varsayılan kapalı) | `TestTokenExposureGuard`: `prod`/`production`/`live` profilinde uygulama açılmaz. | `TestTokenExposureGuardTests` (3 birim) |
| 6 | Mağaza ve panelde güvenlik başlığı yoktu (nosniff, çerçeveleme, referrer). Çerezler `SameSite=Lax` olduğundan çerçeve tıklama sömürüsü zaten zayıf; yine de derinlemesine savunma. | Düşük | `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy` (mağaza `strict-origin-when-cross-origin`, panel `same-origin`). CSP 7. turda eklendi (aşağıda). | `apps/*/tests/security-headers.test.mjs` |

## İncelenip reddedilen adaylar (21)

1. **Geliştirme posta kutusu üretimde:** sağlayıcı yalnız `account.preview-mode=true` ve `prod/production/live` dışı profilde açılır, bean ve uç nokta `mail.provider=dev-mailbox` koşulludur, uç nokta ADMIN. Mevcut testler kapsıyor.
2. **Webhook imza/yeniden oynatma/zamanlama:** HMAC-SHA256, `MessageDigest.isEqual`, zaman sapması penceresi, olay kimliği tekilleştirme, ham gövde saklanmaz.
3. **Fatura belgesi IDOR:** müşteri indirmesi sorguda `account_id` ile sınırlı, başkasının siparişi "yok" ile aynı 404; personel indirmesi rol + denetim.
4. **Kargo etiketi dosya adı/başlık enjeksiyonu:** takip no `[^A-Za-z0-9_-]` ile temizleniyor; etiket indirme WAREHOUSE+ (SUPPORT yok), denetimli.
5. **CSV/XLSX formül enjeksiyonu:** `SpreadsheetWriters.formulaSafe`, `admin-csv.ts`, sipariş dışa aktarması öneklemeli; XLSX'te metin `@` biçimli satır içi dize, ExcelJS'te dize formül olmaz.
6. **Birleştirmeyle SQL:** tüm dinamik parçalar sabit, enum veya `?` yer tutucusu; LIKE kaçışlı; sıralama enum.
7. **Açık yönlendirme (`next`):** `safeNext` (`//`, `\`, kontrol karakteri reddi) giriş sayfasında kullanılıyor; birim testli.
8. **Web vitals kötüye kullanımı:** gövde sınırı, bilinmeyen alan reddi, sabit rota/metrik/cihaz sözlüğü (sınırlı kardinalite), istemci+genel hız sınırı, IP saklanmaz. Veri zehirleme kimliksiz ölçümün doğasıdır.
9. **Yorum ve soru-cevap yetkisi/sınırları:** doğrulanmış e-posta, teslim edilmiş ödenmiş satır, hesap kilidi altında tek yorum, bekleyen sınırı, hesap+IP hız sınırı, sayfa/slug sınırları (20/48).
10. **E-posta değişikliği/geri alma:** alınmış adres için aynı yanıt, token'lar yalnız hash, IP ve hesap hız sınırı, kilit sırası tutarlı, oturumlar kapanır.
11. **Kayıtlı filtre IDOR:** başkasının özel filtresi 404, paylaşılanı yalnız ADMIN değiştirir.
12. **Destek notları:** yalnız yazar 15 dakika içinde düzenler, silme ADMIN, KVKK dışında.
13. **Onayda kendi talebini onaylama:** `long` karşılaştırması, Long önbellek tuzağı yok; test var.
14. **İade tutarı istemciden:** tutar sunucuda satır snapshot'larından, tahsilat sınırı, anahtar+parmak izi ile tekrar güvenli.
15. **XSS:** JSON-LD `<` kaçışlı; etiket HTML'i `esc`; panelde başka `dangerouslySetInnerHTML` yok; müşteri metni React ile kaçışlı.
16. **Yetkisiz yönetim uç noktası:** tüm `/admin` eşlemeleri taranıp `@PreAuthorize` doğrulandı (betikle); yetkisiz çağrı canlıda 401.
17. **Günlüklerde kişisel veri:** işçiler yalnız sınıf adı yazıyor; bildirim hata metninde e-postalar maskeleniyor; token'lar POST gövdesinde.
18. **SSRF:** BFF hedef sabit, kullanıcı URL'si sunucuda çekilmiyor; takip URL'si yalnız `https`.
19. **CSRF kapsamı:** çerezle yetkilenen tüm durum değiştiren önekler (`account`, `cart`, `checkout`, `orders`, `admin`) çift gönderim çerezi ister; kapsam dışı uçlar (webhook, telemetri, operasyon token'ı) çerezsiz.
20. **Zamanlama güvenli karşılaştırma:** sır/imza/token karşılaştırmalarının tümü `MessageDigest.isEqual` veya hash eşitliği.
21. **Medya yükleme türü:** `jpeg/png/webp` izin listesi, boyut ve ölçü denetimi; SVG yok.

## 7. tur: kapatılan riskler

| Risk | Çözüm | Test |
|---|---|---|
| **Hesap numaralandırma (kayıt):** "Account already exists." (400) e-postanın varlığını açıklıyordu. | Kayıt, kayıtlı e-postada da yeni kayıtla aynı yanıtı verir (201, `{accepted: true}`, hesap bilgisi yok). Adres sahibine e-posta gider (doğrulanmış: "bu adresle zaten hesabın var" + parola yenileme bağlantısı; doğrulanmamış: yeni doğrulama bağlantısı), adres başına hız penceresinde en çok bir kez. Yinelenen anahtar yarışı da aynı yanıtı verir. bcrypt maliyeti iki yolda eşit. Giriş (aynı "Invalid credentials", sahte hash ile süre eşitleme), parola sıfırlama ve doğrulama yeniden gönderme zaten tekdüzeydi, doğrulandı. Mağaza metni: "Doğrulama bağlantısı e-postana gönderildi." Kalan sınır: yalnız `ACCOUNT_EXPOSE_TEST_TOKENS` (önizleme/test) açıkken yeni kayıt test token'ı döner, mevcut adres dönmez; üretimde bu mod engelli. Eski 400/409'a dayanan test yoktu. | `AuthEnumerationAndAddressLimitIntegrationTests` (yanıt gövdesi eşitliği, tek bildirim, doğrulanmamış hesap); `account-features-api-integration.spec.ts` (tarayıcıda ikinci kayıt) |
| **IP başına toplam hız sınırı yoktu.** | Müşteri girişi, kayıt, parola sıfırlama/yeniden gönderme ve personel girişi için istemci adresi başına toplam sayaç (mevcut e-posta+IP ve e-posta sınırlarına ek). Varsayılanlar cömert (150/30/30/60), `ACCOUNT_IP_*_MAX_ATTEMPTS` / `STAFF_IP_LOGIN_MAX_ATTEMPTS` ile ayarlanır; adres `COMMERCE_TRUSTED_PROXIES` çözümleyicisinden gelir. CI ve yerel compose 100000 kullanır (üretim varsayılanı gevşetilmedi); entegrasyon testleri `src/test/resources/application.properties` ile yükseltir. | `AuthEnumerationAndAddressLimitIntegrationTests` (429 + `Retry-After`, başka adres etkilenmez) |
| **CSP yoktu.** | Mağaza ve panelde `proxy.ts` ile istek başına nonce'lu politika (Next.js 16 resmi deseni, kök layout `force-dynamic`): `script-src 'self' 'nonce-…' 'strict-dynamic'` (betikte `unsafe-inline`/`unsafe-eval` yok), `style-src 'self' 'nonce-…'` (+ yalnız `style-src-attr 'unsafe-inline'`), `img-src 'self' data: blob:` + medya CDN'i (env), `connect-src 'self'` (+ env), `object-src 'none'`, `base-uri 'self'`, `form-action 'self'` (+ env), `frame-ancestors 'self'`. Her iki uygulamada **enforce** (`*_CSP_MODE=report-only|off` ile gevşetilebilir). Panelde etiket önizleme/yazdırma `<style>` öğeleri nonce'u sayfadan okuyarak üretilir (CSP altında engelleniyordu). Alanlar: `docs/development/ORTAM_DEGISKENLERI.md`. | `tests/csp.test.mjs` (birim); `e2e/csp.spec.ts`, `admin-e2e/csp.spec.ts` (başlık, istek başına yeni nonce, satır içi betiklerde nonce, ihlal yok); tüm mağaza ve panel Playwright testleri `securitypolicyviolation` ve konsol ihlallerinde başarısız olur (2FA QR, barkod tuvali, JSON-LD dahil) |

## Açık riskler (düzeltilmedi)

- **Güvenilen vekil varsayılanı** tüm özel ağ aralıklarını kapsar: aynı özel ağdaki başka bir ana makine `X-Forwarded-For` ile hız sınırını atlatabilir; üretimde `COMMERCE_TRUSTED_PROXIES` dar tutulmalı.
- **Gerçek sağlayıcı webhook biçimleri** (ödeme, kargo, fatura) bilinmiyor; imza/yeniden oynatma denetimi gerçek sağlayıcıyla yeniden gözden geçirilmeli.
- Gövde sınırı chunked isteklerde 400 verir (413 değil); varsayılan 2 MiB'ı aşan meşru bir kullanım çıkarsa `COMMERCE_MAX_BODY_BYTES` ayarlanır.
- **CSP kapsamı:** nonce tüm sayfaların istek başına işlenmesini gerektirir (statik/CDN önbelleği yok; mağaza zaten `force-dynamic`). Yeni harici alan adı (CDN, ödeme sayfası, analitik) eklenince ilgili `*_CSP_*` değişkeni güncellenmeli, yoksa kaynak engellenir (önce `report-only`). `style-src-attr 'unsafe-inline'` kalır (React `style` öznitelikleri); betik çalıştıramaz. İhlal raporu toplanmıyor (`report-uri` yok).
- **IP başına sınırlar** ofis/NAT arkasındaki çok sayıda gerçek kullanıcıyı etkileyebilir; varsayılanlar cömert, ancak gerçek trafikle gözlenip ayarlanmalı. Dağıtık (çok IP'li) saldırıyı yine kenar/WAF katmanı karşılamalı.
- Kayıtlı adres bildirimi adres sahibine e-posta gönderir: sağlayıcı kapalıyken (`ACCOUNT_MAIL_ENABLED=false`) kuyrukta kalır; gerçek e-posta sağlayıcısıyla teslim ve içerik doğrulanmadı.
