# N26 — Kategori görselleri ve doğal mağaza dili

29 Eylül 2026. Tekrarlanan pastel SVG ürün çizimleri kaldırıldı. 14 kategoriye ayrı, doğal ışık ve gündelik malzeme dokuları taşıyan temsili fotoğraf üslubunda görseller eklendi. Ana sayfa hero/kategori kartları, ikincil keşif alanları ve kategori başlıkları sadeleştirildi. Şirketin mavi–mor renkleri marka ve eylem alanlarında korundu.

## Kaynak ve kullanım sınırı

Görseller built-in `image_gen` ile üretildi; gerçek 29 Harf stok ürünlerinin veya şirket mağazasının fotoğrafları değildir. Yalnız kategori/ana sayfa tanıtım görselidir. Ürün kartı/galerisinde API'deki gerçek fotoğraflar önceliklidir; fotoğraf yoksa veya yüklenemezse nötr “Ürün fotoğrafı hazırlanıyor” alanı gösterilir. İlgisiz kategori görseli ürün fotoğrafı olarak kullanılmaz. Fotoğrafı olmayan galeride üç aynı sahte önizleme kaldırıldı.

Varlıklar `apps/storefront/public/images/categories/*.webp` içindedir. 14 kategori + 1280 px hero toplam 615148 bayt; kategori dosyaları 640 px, lazy/async; hero eager/high, sabit boyutlarıyla yüklenir. Dış görsel sunucusuna veya yeni pakete bağımlı değildir. Bilinmeyen kategori başka bir kategorinin resmini almaz. Yeni DB/API/migration ve deployment yok.

## Doğrulama

Doğrulanan kod SHA `d21f1afa86ada037ff7f5a82eed185c9b4751ff7`; [Platform CI 36567273352](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36567273352) altı iş başarılı. Java API 67 test (sıfır hata/atlama), admin 35, storefront 20 ve gerçek PostgreSQL→API→storefront 5 Playwright testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. 320/390/1440 px ana sayfada 14 ayrı görselin yüklenmesi, kategori bağlantıları ve taşma kontrolleri geçti. 320/1440 px ana sayfa ve 320 px kategori ekranları görsel olarak incelendi; ekranlar UI kodu aynı olan ilk CI turundan (36566827107) alındı. İlk turdaki 390 px testinde Next.js'in sakladığı eski route DOM'u nedeniyle yinelenen seçici oluştu; seçici görünür main alanıyla sınırlandı, son tur başarılı. Son kanıt commit'i yalnız dokümantasyondur; test edilen uygulama kodu korunur. Yeni migration veya dış sağlayıcı işlemi yok. Railway üç uygulama servisinin `watchPatterns` değeri `/__manual_release_only__/**`; deployment kimlikleri korunarak PR #38 main'e alınır, canlı yayın açılmaz.

## Gerçek ürün fotoğrafları geldiğinde

Katalog ürün medyasına ürünün kendi fotoğrafı yüklenir. Kategori tanıtım fotoğrafları bu alanı doldurmaz. Sonraki editoryal içerik yönetimi gerekirse kategori görseli, alt metin, mobil odak noktası ve önizleme eklenebilir; bu teslimde yeni panel modülü kurulmadı.

## Üretim promptları

Built-in araç kullanıldı, CLI kullanılmadı. Aşağıdaki promptlarla üretilen PNG'ler WebP olarak optimize edildi; kompozisyonları değiştirilmedi.

### kirtasiye

Dosya: `apps/storefront/public/images/categories/kirtasiye.webp`

Use case: photorealistic-natural. Asset type: category photograph for a Turkish department-store website, stationery and home office hero. A believable close editorial photograph of an ordinary lived-in wooden writing desk by a window: a slightly open cream notebook with blank pages, a few pencils, a blue pen, a ceramic mug and an adult hand casually turning one notebook page at the edge of the frame. Natural midday window light, soft real shadows, visible paper fibers and wood grain, relaxed imperfect arrangement. Warm neutral ivory, oak, muted blue. Landscape 3:2 composition with subjects near center, no embedded text, no logos, no labels, no UI. Avoid illustration, vectors, CGI, plastic 3D render, floating objects, shiny staged luxury, impossible hands. This is illustrative category imagery, not an exact product catalog photograph.

### elektronik

Dosya: `apps/storefront/public/images/categories/elektronik.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A pair of simple dark blue over-ear headphones resting on an oak side table next to a loosely coiled audio cable. Close photograph, soft shadow, linen sofa softly out of focus behind. No other electronics.

### ev-yasam

Dosya: `apps/storefront/public/images/categories/ev-yasam.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: An ordinary inviting living-room corner: woven basket with a casually folded cotton throw, one textured off-white cushion, edge of a wooden side table. Close photograph, real fibers, slight signs of use, warm daylight, no extravagant decor.

### kisisel-bakim

Dosya: `apps/storefront/public/images/categories/kisisel-bakim.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A bathroom shelf with a folded white cotton towel, wooden hairbrush, unlabelled simple amber pump bottle and a small ceramic dish. Soft side daylight, warm stone texture, useful everyday objects with real wear, editorial photo.

### anne-cocuk

Dosya: `apps/storefront/public/images/categories/anne-cocuk.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: Close everyday family moment at a hallway bench: a child's small muted-blue canvas backpack with its zipper open, colored pencils and small notebook nearby, an adult hand tucking the notebook into the bag. Faces out of frame, realistic hand anatomy, casual daylight photograph.

### spor-outdoor

Dosya: `apps/storefront/public/images/categories/spor-outdoor.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A used but clean pair of neutral running shoes, a rolled sage fabric exercise mat and a plain brushed metal water bottle near a home balcony door, cool morning daylight, modest real-life setting, no people.

### bilgisayar-aksesuar

Dosya: `apps/storefront/public/images/categories/bilgisayar-aksesuar.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: An ordinary compact white keyboard and dark wireless mouse on a lightly worn wooden home desk, small edge of closed laptop in the background, overcast soft daylight, slightly diagonal close view, honest textures.

### telefon-aksesuar

Dosya: `apps/storefront/public/images/categories/telefon-aksesuar.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A plain dark smartphone with screen off next to a white wall charging adapter and loosely arranged USB cable on a light linen-covered bedside table, small ordinary everyday arrangement, no logos, close photograph.

### mutfak

Dosya: `apps/storefront/public/images/categories/mutfak.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A small real kitchen counter with an olive wood chopping board, unbranded ceramic cups, a folded striped dish towel and a wooden cooking spoon, morning preparation scene, gently worn materials, airy natural light, no appliances, no food labels.

### ofis

Dosya: `apps/storefront/public/images/categories/ofis.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: Close photo of an everyday home-office desk with plain kraft document folders, a pencil cup, a simple black desk lamp and a half open blank planner, a hand resting casually by the paper edge, daylight, practical modest room, no logos.

### canta-seyahat

Dosya: `apps/storefront/public/images/categories/canta-seyahat.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A practical olive canvas weekend travel bag with a brown leather handle on a simple entry bench, folded blue cotton shirt and a paperback peeking out, hand reaching for handle at frame edge, ready for an ordinary weekend trip, no logos.

### hobi-oyun

Dosya: `apps/storefront/public/images/categories/hobi-oyun.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: Close photo of a kitchen table being used for a hobby afternoon: watercolor paint box, real wooden paintbrushes in a glass, paper with a simple unfinished botanical watercolor, a few colored pencils, adult hand holding one brush naturally. No lettering. Casual imperfect creative activity.

### kitap

Dosya: `apps/storefront/public/images/categories/kitap.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A reader's hands gently holding a plain open paperback on their lap beside a window, a short stack of books with blank unbranded covers on the adjacent wooden side table, warm daylight, focus on paper and natural hands, no readable text or titles, intimate ordinary reading moment.

### pet-shop

Dosya: `apps/storefront/public/images/categories/pet-shop.webp`

Use case: photorealistic-natural. Asset: a single landscape 3:2 category photo for a Turkish everyday department-store website. Natural window light, ordinary believable setting, tactile materials, relaxed imperfect composition, muted true colors, center the main subject for a square thumbnail crop. No text, no logos, no watermark, no collage. Avoid CGI, cartoon, illustration, floating objects, glossy plastic 3D, artificial colored gradient backgrounds. Category illustration, not a specific catalog SKU. Scene: A relaxed healthy domestic tabby cat sitting next to a simple ceramic water bowl and a small knotted rope pet toy on a woven mat in an ordinary home, daylight at floor level, expressive natural cat face centered, true fur detail, no accessories worn by animal.

