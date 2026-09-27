import { StoreHeader } from "@/app/components/store-header";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { StoreProductCard } from "@/app/components/store-product-card";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { loadActiveCampaigns, loadHomeCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

export default async function HomePage() {
  const [catalog, campaigns] = await Promise.all([loadHomeCatalog(), loadActiveCampaigns()]);
  const featured = catalog.products.slice(0, 6);
  const daily = catalog.products.slice(6, 12);
  const apiMode = catalog.source === "api";

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="storefront">
        <div className="storefront__notice" role="status">
          <strong>{"Test mağazası"}</strong>
          <span>
            {apiMode
              ? "Alışveriş akışını deneyebilirsiniz. Bu test ortamında gerçek ödeme alınmaz."
              : "Ürünler, fiyatlar, stok ve kampanya metinleri yalnız arayüz önizlemesidir."}
          </span>
        </div>

        <CampaignStrip campaigns={campaigns} />

        <section className="market-hero" aria-labelledby="market-hero-title">
          <a className="market-hero__main" href="#category-title">
            <div className="market-hero__copy">
              <span className="market-kicker">29 Harf AVM · Mağaza</span>
              <h1 id="market-hero-title">Aradığın ürüne daha hızlı ulaş.</h1>
              <p>Kırtasiyeden elektroniğe, ev yaşamdan spora; sade arama ve güçlü kategori yapısıyla tek mağazada.</p>
              <span className="market-hero__cta">Kategorileri keşfet <span aria-hidden="true">→</span></span>
            </div>
            <div className="market-hero__visual" aria-hidden="true">
              <div className="market-hero__visual-card market-hero__visual-card--back"><DemoProductVisual kind="notebook" tone="peach" /></div>
              <div className="market-hero__visual-card market-hero__visual-card--front"><DemoProductVisual kind="headphones" tone="mint" /></div>
            </div>
          </a>
          <div className="market-hero__side">
            <a className="mini-campaign mini-campaign--warm" href="/kategori/ev-yasam">
              <div><span>Ev & Yaşam</span><strong>Çalışma alanını toparla</strong><small>Kategoriyi incele</small></div>
              <DemoProductVisual kind="organizer" tone="sand" compact />
            </a>
            <a className="mini-campaign mini-campaign--cool" href="/kategori/elektronik">
              <div><span>Elektronik</span><strong>Masana yeni bir ritim</strong><small>Kategoriyi incele</small></div>
              <DemoProductVisual kind="keyboard" tone="ice" compact />
            </a>
          </div>
        </section>

        <section className="market-section" aria-labelledby="category-title">
          <div className="market-section__title"><div><span>Kolay keşif</span><h2 id="category-title">Popüler kategoriler</h2></div></div>
          <div className="category-shortcuts">
            {catalog.categories.map((category) => (
              <a className="category-shortcut" href={`/kategori/${category.slug}`} key={category.slug}>
                <span className="category-shortcut__visual"><DemoProductVisual kind={category.visual} tone="mint" compact /></span>
                <span><strong>{category.shortName}</strong><small>{category.kicker}</small></span>
              </a>
            ))}
          </div>
        </section>

        <section className="market-section market-section--white" aria-labelledby="featured-title">
          <div className="market-section__title">
            <div><span>{apiMode ? "Katalog ürünleri" : "Demo ürünler"}</span><h2 id="featured-title">Öne çıkanlar</h2></div>
            <a href="/arama">Tümünü gör <span aria-hidden="true">→</span></a>
          </div>
          <div className="product-rail">
            {featured.map((product) => <StoreProductCard product={product} key={product.id} />)}
          </div>
        </section>

        <section className="editorial-banner">
          <div>
            <span className="market-kicker">Okul, ofis, ev</span>
            <h2>Günün her anı için daha düzenli bir alışveriş deneyimi.</h2>
            <p>Okul ve ofis ihtiyaçlarını keşfet, çalışma alanına uygun ürünleri bir arada bul.</p>
            <a href="/kategori/kirtasiye">Kırtasiyeyi keşfet <span aria-hidden="true">→</span></a>
          </div>
          <div className="editorial-banner__art"><DemoProductVisual kind="markers" tone="lilac" /><DemoProductVisual kind="lamp" tone="amber" /></div>
        </section>

        {daily.length > 0 && (
          <section className="market-section" aria-labelledby="daily-title">
            <div className="market-section__title"><div><span>Günlük seçimler</span><h2 id="daily-title">İhtiyacına göre keşfet</h2></div></div>
            <div className="product-rail">{daily.map((product) => <StoreProductCard product={product} key={product.id} />)}</div>
          </section>
        )}

        <section className="service-strip" aria-label="Mağaza özellikleri">
          <div><span>01</span><strong>Tek satıcılı yapı</strong><small>29 Harf AVM mağaza deneyimi</small></div>
          <div><span>02</span><strong>Kolay keşif</strong><small>Kategori ve fiyatla ürün ara</small></div>
          <div><span>03</span><strong>Her ekranda yanında</strong><small>Telefondan ve bilgisayardan alışveriş</small></div>
          <div><span>04</span><strong>Sipariş takibi</strong><small>Siparişlerini hesabından takip et</small></div>
        </section>
      </main>
      <footer className="store-footer">
        <div><strong>29 Harf AVM</strong><span>Yeni B2C mağaza test ortamı</span></div>
        <nav aria-label="Alt menü"><a href="/yardim">Yardım</a><a href="#category-title">Kategoriler</a></nav>
      </footer>
    </>
  );
}
