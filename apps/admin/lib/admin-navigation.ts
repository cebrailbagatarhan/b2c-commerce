import type { Staff } from "./admin-client";

export const adminSections = [
  { id: "overview", href: "/", label: "Özet", description: "Üye ve satış görünümü", roles: [] },
  { id: "products", href: "/urunler", label: "Ürünler", description: "Ürün, görsel ve katalog yönetimi", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "catalogHealth", href: "/katalog-sagligi", label: "Katalog sağlığı", description: "Eksik görsel, fiyat, barkod ve veri kalitesi", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "labels", href: "/etiketler", label: "Barkod etiketleri", description: "Barkod etiketi yazdırma ve PDF", roles: ["ADMIN", "MANAGEMENT", "CONTENT", "WAREHOUSE"] },
  { id: "editorial", href: "/vitrin", label: "Vitrin", description: "Kategori ve ana sayfa tasarımı", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "photos", href: "/fotograflar", label: "Fotoğraflar", description: "Toplu fotoğraf ve kapak yönetimi", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "campaigns", href: "/kampanyalar", label: "Kampanyalar", description: "Kampanya ve kupon yönetimi", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "promotions", href: "/otomatik-kampanyalar", label: "Otomatik kampanyalar", description: "Sepette otomatik uygulanan indirim kuralları (CONTENT yalnız görüntüler)", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "recommendations", href: "/birlikte-alinanlar", label: "Birlikte alınanlar", description: "Gerçek siparişlerden ürün önerileri: hesaplama, gizleme, raf anahtarı", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "salesFeeds", href: "/satis-kanallari", label: "Satış kanalları", description: "Google Merchant ürün akışı: durum, dışarıda kalan ürünler ve nedenleri", roles: ["ADMIN", "MANAGEMENT", "CONTENT"] },
  { id: "members", href: "/uyeler", label: "Üyeler", description: "Müşteri hesapları ve giriş geçmişi", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "orders", href: "/siparisler", label: "Siparişler", description: "Sipariş ve gönderim durumu", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "returns", href: "/iadeler", label: "İadeler", description: "İade talepleri ve ürün kabulü", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "warehouse", href: "/depo", label: "Depo", description: "Sipariş toplama, paketleme ve toplama listeleri", roles: ["ADMIN", "MANAGEMENT", "WAREHOUSE"] },
  { id: "productQuestions", href: "/soru-cevap", label: "Soru & Cevap", description: "Ürün soruları, cevaplar ve moderasyon", roles: ["ADMIN", "MANAGEMENT", "SUPPORT", "CONTENT"] },
  { id: "productReviews", href: "/degerlendirmeler", label: "Değerlendirmeler", description: "Doğrulanmış ürün değerlendirmeleri ve moderasyon", roles: ["ADMIN", "MANAGEMENT", "SUPPORT", "CONTENT"] },
  { id: "invoices", href: "/faturalar", label: "Faturalar", description: "Fatura hazırlığı ve entegrasyon durumu", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "orderExports", href: "/erp-aktarim", label: "ERP aktarımı", description: "Ödenmiş siparişlerin ERP'ye aktarımı ve yeniden deneme", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "cannedReplies", href: "/destek/hazir-yanitlar", label: "Hazır yanıtlar", description: "Destek ekibi için yanıt şablonları", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "approvals", href: "/onaylar", label: "Onay bekleyenler", description: "İkinci kişi onayı bekleyen iade ve personel işlemleri", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "payments", href: "/odeme-uzlastirma", label: "Ödeme uzlaştırma", description: "Geç, uyuşmayan ve incelemedeki ödemeler", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "notifications", href: "/bildirimler", label: "Bildirimler", description: "E-posta teslimatı ve yeniden deneme", roles: ["ADMIN", "MANAGEMENT", "SUPPORT"] },
  { id: "devMailbox", href: "/gelistirme-posta", label: "Geliştirme posta kutusu", description: "Yerelde render edilen e-postalar (yalnız önizleme)", roles: ["ADMIN"] },
  { id: "sales", href: "/satis-tahmini", label: "Satış tahmini", description: "Ciro ve sipariş tahminleri", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "salesReports", href: "/raporlar", label: "Satış raporları", description: "Ciro, kategori, marka, kupon ve iade raporları", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "demand", href: "/stok-talep", label: "Stok / talep", description: "Ürün talebi ve stok kapsama süresi", roles: ["ADMIN", "MANAGEMENT", "WAREHOUSE"] },
  { id: "anomalies", href: "/veri-uyarilari", label: "Veri uyarıları", description: "Anormal stok ve fiyat değişiklikleri", roles: ["ADMIN", "MANAGEMENT", "WAREHOUSE", "CONTENT"] },
  { id: "security", href: "/guvenlik", label: "Hesap güvenliği", description: "İki adımlı doğrulama ve kurtarma kodları", roles: [] },
  { id: "staff", href: "/personel", label: "Personel", description: "Personel hesapları ve roller", roles: ["ADMIN"] },
  { id: "systemHealth", href: "/sistem-durumu", label: "Sistem durumu", description: "İş kuyrukları, senkronizasyon ve uzlaştırma", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "webVitals", href: "/performans", label: "Performans", description: "Saha web vitals: LCP, INP, CLS p75 değerleri", roles: ["ADMIN", "MANAGEMENT"] },
  { id: "audit", href: "/denetim", label: "Denetim kaydı", description: "Yönetici işlem geçmişi", roles: ["ADMIN", "MANAGEMENT"] },
] as const;

export type AdminSectionId = typeof adminSections[number]["id"];
export function canAccess(staff: Staff, section: AdminSectionId) {
  const item = adminSections.find((entry) => entry.id === section)!;
  return item.roles.length === 0 || item.roles.some((role) => staff.roles.includes(role));
}
export function isActiveSection(pathname: string, href: string) {
  return href === "/" ? pathname === "/" : pathname === href || pathname.startsWith(`${href}/`);
}
