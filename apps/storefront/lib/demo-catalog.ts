export type DemoVisualKind =
  | "headphones"
  | "keyboard"
  | "organizer"
  | "lamp"
  | "notebook"
  | "markers"
  | "dryer"
  | "care"
  | "backpack"
  | "blocks"
  | "bottle"
  | "yoga";

export type DemoCategory = {
  slug: string;
  name: string;
  shortName: string;
  kicker: string;
  description: string;
  visual: DemoVisualKind;
};

export type DemoProduct = {
  id: string;
  slug: string;
  categorySlug: string;
  brand: string;
  name: string;
  shortDescription: string;
  priceMinor: number;
  currency: "TRY";
  visual: DemoVisualKind;
  tone: string;
  features: string[];
  featured?: boolean;
  source?: "fixture" | "api";
  imageUrl?: string;
  imageAlt?: string;
  images?: Array<{ url: string; altText?: string }>;
  videoUrl?: string;
  videoDurationMs?: number;
  stockQuantity?: number;
  skuCode?: string;
  variants?: Array<{ skuCode: string; barcode: string | null; label: string; priceMinor: number; stockQuantity: number; saleUnit?: string | null; packageQuantity?: number | null }>;

};

export const categories: DemoCategory[] = [
  { slug: "elektronik", name: "Elektronik", shortName: "Elektronik", kicker: "Teknoloji", description: "Gününe eşlik eden kulaklıkları ve elektronik ürünleri keşfet.", visual: "headphones" },
  { slug: "ev-yasam", name: "Ev & Yaşam", shortName: "Ev & Yaşam", kicker: "Yaşam", description: "Evine küçük bir dokunuş: düzenleme, aydınlatma ve günlük ihtiyaçlar.", visual: "organizer" },
  { slug: "kirtasiye", name: "Kırtasiye", shortName: "Kırtasiye", kicker: "Okul & Ofis", description: "Yeni bir defter, sevdiğin bir kalem; okul ve çalışma masan için ihtiyaçlar.", visual: "notebook" },
  { slug: "kisisel-bakim", name: "Kişisel Bakım", shortName: "Kişisel Bakım", kicker: "Bakım", description: "Kendine ayırdığın zaman için bakım cihazları ve günlük ihtiyaçlar.", visual: "dryer" },
  { slug: "anne-cocuk", name: "Anne & Çocuk", shortName: "Anne & Çocuk", kicker: "Aile", description: "Okula, oyuna ve birlikte geçirdiğiniz zamana eşlik eden ihtiyaçlar.", visual: "backpack" },
  { slug: "spor-outdoor", name: "Spor & Outdoor", shortName: "Spor", kicker: "Aktif Yaşam", description: "Yürüyüşte, antrenmanda ve açık havada yanında olacak ürünler.", visual: "bottle" },
  { slug: "bilgisayar-aksesuar", name: "Bilgisayar & Aksesuar", shortName: "Bilgisayar", kicker: "Teknoloji", description: "Bilgisayar çevre birimleri ve masaüstü aksesuarları.", visual: "keyboard" },
  { slug: "telefon-aksesuar", name: "Telefon & Aksesuar", shortName: "Telefon", kicker: "Mobil", description: "Şarj, güç ve günlük mobil aksesuarlar.", visual: "headphones" },
  { slug: "mutfak", name: "Mutfak", shortName: "Mutfak", kicker: "Ev", description: "Mutfak düzeni ve günlük kullanım ürünleri.", visual: "bottle" },
  { slug: "ofis", name: "Ofis", shortName: "Ofis", kicker: "Çalışma", description: "Masaüstü ve evrak düzeni için ofis ürünleri.", visual: "organizer" },
  { slug: "canta-seyahat", name: "Çanta & Seyahat", shortName: "Çanta", kicker: "Seyahat", description: "Günlük taşıma ve seyahat düzenleme ürünleri.", visual: "backpack" },
  { slug: "hobi-oyun", name: "Hobi & Oyun", shortName: "Hobi", kicker: "Keyif", description: "Hobi, üretim ve oyun zamanı için ürünler.", visual: "blocks" },
  { slug: "kitap", name: "Kitap", shortName: "Kitap", kicker: "Okuma", description: "Okuma, planlama ve çocuk kitapları seçkisi.", visual: "notebook" },
  { slug: "pet-shop", name: "Pet Shop", shortName: "Pet Shop", kicker: "Dostlarımız", description: "Evcil hayvanların günlük ihtiyaçları için ürünler.", visual: "blocks" },
];

export const products: DemoProduct[] = [
  {
    id: "demo-elec-01", slug: "studio-kablosuz-kulaklik", categorySlug: "elektronik", brand: "Örnek Seçkisi",
    name: "Studio Kablosuz Kulaklık", shortDescription: "Günlük kullanım için sade tasarımlı demo kulaklık.",
    priceMinor: 249990, currency: "TRY", visual: "headphones", tone: "mint",
    features: ["Kablosuz bağlantı", "Katlanabilir gövde", "USB-C şarj"], featured: true,
  },
  {
    id: "demo-elec-02", slug: "compact-tr-klavye", categorySlug: "elektronik", brand: "Örnek Seçkisi",
    name: "Compact TR Klavye", shortDescription: "Masaüstü çalışma alanları için kompakt demo klavye.",
    priceMinor: 139900, currency: "TRY", visual: "keyboard", tone: "ice",
    features: ["Türkçe Q düzen", "Kompakt gövde", "Sessiz tuş yapısı"], featured: true,
  },
  {
    id: "demo-home-01", slug: "moduler-masaustu-duzenleyici", categorySlug: "ev-yasam", brand: "Örnek Home",
    name: "Modüler Masaüstü Düzenleyici", shortDescription: "Çalışma alanını düzenlemek için modüler demo ürün.",
    priceMinor: 64990, currency: "TRY", visual: "organizer", tone: "sand",
    features: ["3 bölmeli yapı", "Kolay temizlenen yüzey", "Masaüstü kullanım"], featured: true,
  },
  {
    id: "demo-home-02", slug: "soft-light-masa-lambasi", categorySlug: "ev-yasam", brand: "Örnek Home",
    name: "Soft Light Masa Lambası", shortDescription: "Okuma ve çalışma masası için sıcak ışıklı demo lamba.",
    priceMinor: 89990, currency: "TRY", visual: "lamp", tone: "amber",
    features: ["Ayarlanabilir başlık", "Dokunmatik kontrol", "Kompakt taban"],
  },
  {
    id: "demo-stationery-01", slug: "daily-grid-defter", categorySlug: "kirtasiye", brand: "Örnek Paper",
    name: "Daily Grid Spiralli Defter", shortDescription: "Notlar ve günlük planlama için kareli demo defter.",
    priceMinor: 18990, currency: "TRY", visual: "notebook", tone: "peach",
    features: ["A5 boyut", "Kareli iç sayfa", "Spiral cilt"], featured: true,
  },
  {
    id: "demo-stationery-02", slug: "soft-tip-marker-seti", categorySlug: "kirtasiye", brand: "Örnek Paper",
    name: "Soft Tip 6'lı Marker Seti", shortDescription: "Çalışma ve planlama için yumuşak tonlu demo marker seti.",
    priceMinor: 14990, currency: "TRY", visual: "markers", tone: "lilac",
    features: ["6 renk", "Kesik uç", "Su bazlı mürekkep"], featured: true,
  },
  {
    id: "demo-care-01", slug: "compact-sac-kurutma-makinesi", categorySlug: "kisisel-bakim", brand: "Örnek Care",
    name: "Compact Saç Kurutma Makinesi", shortDescription: "Ev ve seyahat kullanımı için kompakt demo cihaz.",
    priceMinor: 109990, currency: "TRY", visual: "dryer", tone: "rose",
    features: ["2 hız kademesi", "Katlanabilir sap", "Dar başlık"],
  },
  {
    id: "demo-care-02", slug: "daily-care-set", categorySlug: "kisisel-bakim", brand: "Örnek Care",
    name: "Daily Care 3'lü Bakım Seti", shortDescription: "Günlük kişisel bakım rutini için demo set.",
    priceMinor: 45990, currency: "TRY", visual: "care", tone: "sage",
    features: ["3 parçalı set", "Seyahat çantası", "Kompakt ambalaj"],
  },
  {
    id: "demo-kids-01", slug: "mini-school-sirt-cantasi", categorySlug: "anne-cocuk", brand: "Örnek Kids",
    name: "Mini School Sırt Çantası", shortDescription: "Günlük okul kullanımı için hafif demo sırt çantası.",
    priceMinor: 79990, currency: "TRY", visual: "backpack", tone: "sky",
    features: ["Ayarlanabilir askı", "Ön cep", "Hafif gövde"], featured: true,
  },
  {
    id: "demo-kids-02", slug: "renkli-yapi-bloklari", categorySlug: "anne-cocuk", brand: "Örnek Kids",
    name: "Renkli Yapı Blokları", shortDescription: "Serbest oyun için büyük parçalı demo blok seti.",
    priceMinor: 52990, currency: "TRY", visual: "blocks", tone: "play",
    features: ["Büyük parçalar", "Saklama kutusu", "Serbest oyun"],
  },
  {
    id: "demo-sport-01", slug: "active-steel-matara", categorySlug: "spor-outdoor", brand: "Örnek Active",
    name: "Active Steel Matara", shortDescription: "Günlük kullanım ve spor için çelik demo matara.",
    priceMinor: 69990, currency: "TRY", visual: "bottle", tone: "aqua",
    features: ["750 ml", "Çelik gövde", "Taşıma halkası"], featured: true,
  },
  {
    id: "demo-sport-02", slug: "comfort-yoga-mati", categorySlug: "spor-outdoor", brand: "Örnek Active",
    name: "Comfort Yoga Matı", shortDescription: "Ev egzersizi için kaymaz yüzeyli demo mat.",
    priceMinor: 84990, currency: "TRY", visual: "yoga", tone: "violet",
    features: ["6 mm kalınlık", "Taşıma bandı", "Kaymaz yüzey"],
    skuCode: "DEMO-YOGA-01",
    variants: [
      { skuCode: "DEMO-YOGA-01", barcode: "0008690001", label: "Renk: Mor · 6 mm", priceMinor: 84990, stockQuantity: 4, saleUnit: "ADET", packageQuantity: 1 },
      { skuCode: "DEMO-YOGA-02", barcode: "0008690002", label: "Renk: Lacivert · 8 mm", priceMinor: 94990, stockQuantity: 2, saleUnit: "ADET", packageQuantity: 1 },
    ],
  },
];

export function formatDemoPrice(priceMinor: number) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(priceMinor / 100);
}

export function getCategory(slug: string) {
  return categories.find((category) => category.slug === slug);
}

export function getProduct(slug: string) {
  return products.find((product) => product.slug === slug);
}

export function getProductsByCategory(slug: string) {
  return products.filter((product) => product.categorySlug === slug);
}
