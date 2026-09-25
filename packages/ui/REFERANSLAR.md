# N02 tasarım referansları — 25 Eylül 2026

Bu notlar rakip varlıklarını kopyalamak için değil, güncel Türkiye e-ticaret bilgi mimarisindeki ortak kullanıcı beklentilerini görmek için tutulur.

## Trendyol

Kaynak: https://www.trendyol.com/

25 Eylül 2026 incelemesinde üst bölümde ürün/kategori/marka araması, giriş, favoriler ve sepet aksiyonları ile yoğun kategori navigasyonu birlikte sunuluyor. Yeni 29 Harf header'ı bu **arama önceliği + kısa aksiyon kümesi + kategori erişimi** prensibini alır; Trendyol logosu, rengi, ikonları, metinleri veya birebir ölçüleri kopyalanmaz.

## Hepsiburada

Kaynaklar:
- https://www.hepsiburada.com/
- https://investor.hepsiburada.com/uploads/HEPS-20-F-2024.pdf (7 Nisan 2025 tarihli yayımlanmış arayüz ekranı)

Güncel mağaza geniş ürün keşfi ve popüler aramaları öne çıkarıyor. Yayımlanmış arayüz ekranında arama, konum/hesap/sepet aksiyon kümesi, yatay kategori menüsü ve ürün kartı sıraları görülüyor. 29 Harf'te **net ürün kartı hiyerarşisi + masaüstünde yatay kategori + mobilde drawer** prensibi kullanılır; Hepsiburada marka varlıkları ve birebir görsel dili alınmaz.

## 29 Harf yönü

- Kimlik: koyu yeşil ana marka rengi, kontrollü turuncu vurgu, açık nötr yüzey.
- Logo: mevcut `public/dist/img/logo.svg` 29 Harf işaretini içeriyor ancak “AVM B2B” yazdığı için B2C storefront'ta doğrudan kullanılmıyor. Yetkili B2C varlık gelene kadar yalnız “29 Harf AVM” metin/şekil markası kullanılır.
- Erişilebilirlik: ana metin ve aksiyon renkleri WCAG AA kontrast hedefiyle seçildi; klavye focus halkası görünür tutulur; modal/drawer native `<dialog>.showModal()` ile odak sınırı ve Escape davranışı kullanır.
- Responsive: 1440 px'te tam arama/aksiyon/kategori; 390 px'te menü + kompakt marka + sepet ve ikinci satır arama.
