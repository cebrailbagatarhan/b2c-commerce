# N06 — gerçek Netsis EXT doğrulama hazırlığı

Durum: **DIS_BAGIMLILIK**

N05 ile uygulama tarafındaki güvenli senkronizasyon çekirdeği hazırdır. N06'nın kabulü ise gerçek ve yetkili Logo Netsis test ortamına bağlıdır. Repository ve mevcut Railway test ortamı 25 Eylül 2026 tarihinde kontrol edildi; gerçek Netsis bağlantısını kurmaya yetecek ortam bilgisi bulunamadı.

## Doğrulanan mevcut durum

Repository içinde yalnız konfigürasyon isimleri / boş örnek değerler vardır. Gerçek endpoint, Netsis ürün/sürüm, auth sözleşmesi, firma, şube, depo, B2C fiyat listesi ve delta/version alanı kayıtlı değildir.

Railway commerce-api servisinde `NETSIS_*` isimli çalışma zamanı değişkeni bulunmamaktadır.

Bu nedenle:
- REST endpoint veya path uydurulmaz.
- auth/token yöntemi tahmin edilmez.
- ERP veritabanına doğrudan okuma/yazma yapılmaz.
- NetOpenX'in Linux/Java içinde çalışacağı varsayılmaz.
- gerçek EXT kanıtı olmadan N06 TAMAMLANDI yapılmaz.

## N06'yı açmak için gereken dış girdiler

Secret değerler chat/repository içine yazılmamalı; Railway/environment secret olarak girilmelidir.

1. Kullanılan **Logo Netsis ürün adı ve tam sürümü/build'i**.
2. Desteklenen entegrasyon yolu:
   - Netsis REST/servis API, veya
   - NetOpenX.
3. REST ise:
   - yetkili test base URL,
   - auth yöntemi ve token/login akışı,
   - ürün/SKU okuma endpoint sözleşmesi,
   - fiyat endpoint/alanı,
   - stok endpoint/alanı,
   - delta/version/update alanı ve pagination/cursor semantiği.
4. NetOpenX ise:
   - desteklenen Windows sürümü,
   - NetOpenX/COM bileşen sürümü,
   - bridge çalıştırılabilecek yetkili Windows host,
   - çağrı ve kimlik doğrulama sözleşmesi.
5. Test firma kodu.
6. Test şube kodu.
7. Satışa esas depo veya depo kümesi.
8. B2C perakende fiyat listesi / fiyat alanı.
9. Fiyatın KDV dahil/haric semantiği ve KDV alanının anlamı.
10. Yetkili test kullanıcı/token bilgisi.
11. Ürün, fiyat ve stok için güvenle doğrulanabilecek en az bir test stok kodu/SKU.
12. Delta senaryosu için kontrollü değiştirilebilen bir test kayıt veya bilinen update/version değeri.

## Bağlantı geldiğinde uygulanacak adapter

Gerçek bilgiye göre yalnız bir adapter etkinleştirilecek:

- `rest`: Spring Boot içinden HTTPS Netsis REST adapter.
- `netopenx-bridge`: Windows üzerinde küçük, kontrollü bridge; Linux commerce-api bridge'i HTTPS üzerinden çağırır.

Her iki durumda adapter mevcut N05 `CatalogGateway` sözleşmesine bağlanır. Storefront hiçbir zaman doğrudan Netsis'e gitmez.

## Kabul koşusu

Gerçek test ortamında aşağıdaki kanıtların tamamı gerekir:

1. **Bağlantı / auth:** yetkili istek başarılı; secret/log çıktısı redakte.
2. **Ürün:** bilinen test stok kodu doğru ad/SKU ile okunur.
3. **Fiyat:** seçilen B2C fiyat listesi değeri okunur; TRY ve KDV dahil/haric semantiği işletme verisiyle doğrulanır.
4. **Stok:** yalnız seçilmiş depo/depo kümesi kullanılır; başka depoların yanlışlıkla toplanmadığı gösterilir.
5. **Delta:** başlangıç watermark/version alınır; kontrollü değişiklikten sonra delta yalnız beklenen kaydı getirir.
6. **İlk sync:** gerçek kayıt PostgreSQL katalog projection'ına yazılır.
7. **Tekrar sync:** aynı dış veri ikinci çalışmada duplicate veya gereksiz update üretmez.
8. **Yeni revision:** kontrollü değişiklik yeni revision ile local projection'ı günceller.
9. **Hata kurtarma:** Netsis timeout/5xx veya bridge arızasında sync FAILED olur; mevcut ürünler topluca pasifleştirilmez ve worker retry/backoff ile güvenli kalır.
10. **Merchandising sınırı:** B2C slug/açıklama/yayın/görsel alanı gerçek sync sonrasında korunur.
11. **Redakte kanıt:** istek/yanıt örneğinde parola/token, müşteri verisi ve gereksiz ticari veri bulunmaz.

## N06 tamamlanma kaydı için kanıt

- Netsis ürün/sürüm ve entegrasyon yöntemi.
- Adapter commit/PR.
- Redakte edilmiş gerçek EXT istek/yanıt özeti.
- Firma/şube/depo ve B2C fiyat listesi eşleme sonucu.
- KDV semantiği doğrulaması.
- Full + iki tekrar sync sonucu.
- Delta değişiklik sonucu.
- Hata kurtarma sonucu.
- PostgreSQL sync run/record kanıtı.
- Kullanılan test stok kodu gerekiyorsa redakte edilmiş biçimde.

## Şu an ilerleyebilen işler

N06 dış girdisi N07'yi bloklamaz. N07, N04/N05 test katalog projection'ı ve typed API üzerinden storefront'un gerçek backend zincirine bağlanmasıyla ilerleyebilir. Gerçek ERP verisinin kabulü daha sonra bu N06 koşusuyla tamamlanır.

N15 ve N21/N22 gibi gerçek ERP operasyonu isteyen kartlar N06 tamamlanana kadar bağımlı kalır.
