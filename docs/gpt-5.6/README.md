# GPT-5.6 başlangıç — 29 Harf AVM

Güncelleme: 26 Eylül 2026. Hedef, 29 Harf AVM için ikas düzeyinde işletilebilir mağaza yönetimi ve Trendyol/Hepsiburada alışveriş deneyiminden yararlanan tek satıcılı B2C satış sistemidir. **React + TypeScript + Next.js; Java + Spring Boot** kararı geçerlidir. Mevcut B2B ve eski Laravel uygulaması korunur.

## Okuma sırası

1. Repo kökündeki AGENTS.md.
2. [YOL_HARITASI.md](YOL_HARITASI.md): şirketin mevcut yapısı, dönüşüm, müşteri ekranları, panel ve satış kapıları.
3. [ILERLEME.md](ILERLEME.md): gerçekleşen teslimler, açık PR ve dış bağımlılıklar.
4. [UYGULAMA_PLANI.md](UYGULAMA_PLANI.md): R00–R16 güncel iş paketleri, dosyalar, regresyonlar ve model devir talimatı.
5. Seçilen N kapsamı için [GOREVLER.md](GOREVLER.md).
6. Netsis işinde [NETSIS_ENTEGRASYON.md](NETSIS_ENTEGRASYON.md) ve [N06 kabul dosyası](N06-NETSIS-EXT-DOGRULAMA.md).

## Şimdi nereden başlanacak?

Yeni uygulama temeli, katalog, arama, hesap, sepet, checkout ve sipariş domain'i vardır. N00–N03'ü yeniden başlatma. Önce R00 ile güncel main ve açık PR'ları kontrol et; PR #23'te hazırlanmış düzeltmeleri tekrar yazma. Ardından bağımlılığı hazır en yüksek öncelikli paketi uygula. N16/N18/N19'da kod bulunan fakat tam kabulü bitmemiş alanlar vardır; bir dosyanın bulunması üretim kabulü değildir.

## GPT-5.6 Sol'a devir

> AGENTS.md ve yukarıdaki okuma sırasını izle. Amacımız yalnız görünüş değil; doğru ürün/varyant/birim, güvenilir tahsilat ve stok, Netsis belgesi, kargo, iade/refund ve personelin günlük operasyonudur. Mevcut React/Java kodunu geliştir; yeni PHP modülü yazma. Analiz ZIP'ini yardımcı kaynak say, iddiaları güncel kod ve testle doğrula. UYGULAMA_PLANI.md R00'dan başla. Her paketi küçük PR, regresyon ve gerçek kanıtla tamamla. Dış servis bilgisi yoksa o alt kabulü DIS_BAGIMLILIK kaydet, bağımsız işe devam et. Canlı satış kapısını fixture/mock ile geçmiş sayma. ILERLEME.md'yi güncelle.

Bu belge güncellemesi uygulama veya canlı site onarımı değildir. Site erişim sınırı ve mevcut kod kanıtı yol haritasında belirtilmiştir.

## Arşiv

[24 Eylül planı](arsiv/2026-09-24/README.md) tarihsel kayıttır; Laravel talimatları aktif geliştirme yönü değildir. N00–N23 ana kartları korunur; R00–R16 bu kartların güncel kalan iş paketleridir.
