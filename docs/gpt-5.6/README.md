# GPT-5.6 başlangıç — 29 Harf AVM

Hedef: 29 Harf'in kendi ürünlerini sattığı tek satıcılı B2C mağaza ve yönetim paneli. React/TypeScript/Next.js ve Java/Spring Boot kullanılır. Cari ekstre, bayi girişi ve çok satıcılı pazaryeri kapsam dışıdır.

27 Eylül 2026 kullanıcı talimatıyla eski Laravel/Livewire kodu ve T görev arşivi kaldırıldı. Eski dosyaları koruma talimatı artık geçerli değildir. Önceki sürümler Git geçmişindedir.

## Okuma sırası

1. [Kök kurulum rehberi](../../README.md) ve [AGENTS.md](../../AGENTS.md).
2. [YOL_HARITASI.md](YOL_HARITASI.md) — ürün ve mimari.
3. [ILERLEME.md](ILERLEME.md) — teslim ve doğrulama kayıtları.
4. [GOREVLER.md](GOREVLER.md) — görevlerin kabul ölçütleri.
5. Canlıya geçişte [N21_CANLI_VERITABANI.md](N21_CANLI_VERITABANI.md) — yedek, restore, migration ve satış açılışı kapıları.
6. Netsis işinde [NETSIS_ENTEGRASYON.md](NETSIS_ENTEGRASYON.md).
7. Ayrıntılı kalan iş paketleri için [UYGULAMA_PLANI.md](UYGULAMA_PLANI.md) (R00–R16; 26 Eylül tarihli statik inceleme, yalnız yardımcı kaynaktır, önce güncel main ve ILERLEME.md ile doğrulanır).

## Uygulayıcı talimatı

Güncel main ve açık PR'ları kontrol et; yapılmış N00–N13 işlerini yeniden başlatma. Mevcut kodla ilerleme kayıtlarını karşılaştırarak sıradaki eksik kabul ölçütünü seç. Yeni özellikleri apps/storefront, apps/admin ve services/commerce-api içinde geliştir. Laravel/cari ekranlarını geri getirme. Gerçek ödeme, Netsis, kargo ve e-posta erişimini uydurma; test doubles ile gerçek entegrasyonu ayrı raporla. Her teslimde çalıştırılan testler, kalan engeller ve sonraki görev açık olmalı.

PR #23 hata düzeltmeleri ve PR #24 ayrıntılı uygulama planı temizlik başlangıcında açıktır. Bu temizlik onları kendiliğinden birleştirmez. Özellikle PR #24'teki eski kodu koruma ifadeleri, 27 Eylül kararıyla uyumlu hale getirilmeden main'e alınmamalıdır.

E-fatura/e-arşiv hazırlığında [N15_FATURA_HAZIRLIGI.md](N15_FATURA_HAZIRLIGI.md) kapsam ve gerçek entegratöre geçiş kapılarını okuyun.

Ürün kodları, barkod, varyant/import/etiket işleri ve güncel rakip karşılaştırması: [N24_KATALOG_VE_RAKIP_YOL_HARITASI.md](N24_KATALOG_VE_RAKIP_YOL_HARITASI.md).

Koleksiyonlar, Yakında ve ürün karşılaştırma: [N25_KOLEKSIYON_VE_KARSILASTIRMA.md](N25_KOLEKSIYON_VE_KARSILASTIRMA.md).

Kategori görselleri ve mağaza dili: [N26_DOGAL_GORSEL_DIL.md](N26_DOGAL_GORSEL_DIL.md).

Vitrin ve fotoğraf yönetimi: [N27](N27_VITRIN_VE_FOTOGRAF_YONETIMI.md).

Satış kanalları (Google Merchant ürün akışı): [N23_SATIS_KANALLARI.md](N23_SATIS_KANALLARI.md).
