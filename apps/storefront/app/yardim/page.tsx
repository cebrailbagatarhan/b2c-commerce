import { canonicalUrl } from "@/lib/seo";
import { StoreHeader } from "@/app/components/store-header";

export const metadata = { title: "Yardım merkezi", ...(canonicalUrl("/yardim") ? { alternates: { canonical: canonicalUrl("/yardim")! } } : {}) };

export default function HelpPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <header className="search-heading">
          <span>Destek</span>
          <h1>Yardım merkezi</h1>
          <p>Mağaza kullanımı, hesap, sepet ve sipariş akışıyla ilgili temel bilgiler.</p>
        </header>
        <section className="account-section">
          <div className="account-section__heading"><div><span>Alışveriş</span><h2>Sık sorulanlar</h2></div></div>
          <div className="favorite-list">
            <article><div><strong>Ürün nasıl aranır?</strong><small>Üst arama alanından ürün adı, kategori veya marka ile arayabilirsin.</small></div></article>
            <article><div><strong>Favoriler nerede?</strong><small>Giriş yaptıktan sonra Hesabım → Favoriler bölümünde saklanır.</small></div></article>
            <article><div><strong>Sepet kaybolur mu?</strong><small>Sepetin sunucuda saklanır. Aynı tarayıcıda sayfayı yenilediğinde ürünlerin korunur. Tarayıcı çerezlerini silersen misafir sepetine erişimini kaybedebilirsin.</small></div></article>
            <article><div><strong>Sipariş takibi nasıl yapılır?</strong><small>Sipariş oluşturulduktan sonra Sipariş Takibi veya Hesabım üzerinden durum ve kargo bilgisi görüntülenir.</small></div></article>
          </div>
        </section>
      </main>
    </>
  );
}
