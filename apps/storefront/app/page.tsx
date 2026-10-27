import { brand } from "@29harf/ui/brand";
import { JsonLd } from "@/app/components/json-ld";
import { organizationJsonLd, websiteJsonLd } from "@/lib/seo";
import { loadEditorial } from "@/lib/editorial";
import { Fragment, type ReactNode } from "react";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryPhoto } from "@/app/components/category-photo";
import { StoreProductCard } from "@/app/components/store-product-card";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { loadActiveCampaigns, loadHomeCatalog } from "@/lib/catalog-data";
import { loadProductRatings } from "@/lib/product-rating-server";
import { RecentlyViewedRail } from "@/app/components/recently-viewed-rail";

export const dynamic = "force-dynamic";

export default async function HomePage() {
  const [catalog, campaigns, editorial] = await Promise.all([loadHomeCatalog(), loadActiveCampaigns(), loadEditorial()]);
  const categoryImage = (slug:string) => editorial?.categories.find(c=>c.slug===slug)?.image;
  const rank = (slug:string) => {const i=editorial?.categories.findIndex(c=>c.slug===slug)??-1;return i<0?1000:i;};
  const categories = [...catalog.categories].sort((a,b)=>rank(a.slug)-rank(b.slug));
  const featured = catalog.products.slice(0, 6);
  const daily = catalog.products.slice(6, 12);
  const apiMode = catalog.source === "api";
  const ratings = await loadProductRatings([...featured, ...daily]);

  const sections: Record<string,ReactNode> = {
hero: (<section className="home-story" aria-labelledby="market-hero-title">
          <div className="home-story__copy">
            <span className="home-story__eyebrow">{brand.name}</span>
            <h1 id="market-hero-title">{editorial?.hero.title ?? <>Günlük hayatına<br />küçük bir yenilik.</>}</h1>
            <p>{editorial?.hero.text ?? "Masan için bir defter, evin için küçük bir dokunuş. İhtiyacın olanları birlikte keşfedelim."}</p>
            <a className="home-story__link" href={editorial?.hero.href ?? "#category-title"}>{editorial?.hero.label ?? "Kategorileri keşfet"} <span aria-hidden="true">→</span></a>
          </div>
          <div className="home-story__image"><CategoryPhoto slug="kirtasiye" hero priority image={editorial?.hero.image} /></div>
        </section>),
categories: (<section className="market-section" aria-labelledby="category-title">
          <div className="market-section__title"><div><span>Neye ihtiyacın var?</span><h2 id="category-title">Kategoriler</h2></div></div>
          <div className="category-shortcuts">
            {categories.map((category) => (
              <a className="category-shortcut" href={`/kategori/${category.slug}`} key={category.slug}>
                <span className="category-shortcut__visual"><CategoryPhoto slug={category.slug} image={categoryImage(category.slug)} /></span>
                <span><strong>{category.name}</strong><small>Keşfet <span aria-hidden="true">→</span></small></span>
              </a>
            ))}
          </div>
        </section>),
featured: (<section className="market-section market-section--white" aria-labelledby="featured-title">
          <div className="market-section__title">
            <div><span>{apiMode ? "Katalog ürünleri" : "Demo ürünler"}</span><h2 id="featured-title">Öne çıkanlar</h2></div>
            <a href="/arama">Tümünü gör <span aria-hidden="true">→</span></a>
          </div>
          <div className="product-rail">
            {featured.map((product) => <StoreProductCard product={product} ratings={ratings} key={product.id} />)}
          </div>
        </section>),
stories: (<section className="home-stories" aria-label="İhtiyacına göre keşfet">
          {editorial?.stories.length ? editorial.stories.map((item,i)=><a href={item.href} key={i}>
            <div><CategoryPhoto slug="" image={item.image} /></div><span><h2>{item.title}</h2><p>{item.text}</p><strong>Keşfet →</strong></span>
          </a>) : ([
            { slug: "ev-yasam", title: "Evinin küçük ihtiyaçları", text: "Düzenli, rahat, tam sana göre." },
            { slug: "elektronik", title: "Gününe eşlik eden teknoloji", text: "Evde, yolda, çalışma masanda." },
          ].filter(item => catalog.categories.some(category => category.slug === item.slug)).map(item => <a href={`/kategori/${item.slug}`} key={item.slug}>
            <div><CategoryPhoto slug={item.slug} image={categoryImage(item.slug)} /></div><span><h2>{item.title}</h2><p>{item.text}</p><strong>Ürünleri keşfet →</strong></span>
          </a>))}

        </section>),
daily: (daily.length > 0 && <section className="market-section" aria-labelledby="daily-title">
            <div className="market-section__title"><div><span>Günlük seçimler</span><h2 id="daily-title">İhtiyacına göre keşfet</h2></div></div>
            <div className="product-rail">{daily.map((product) => <StoreProductCard product={product} ratings={ratings} key={product.id} />)}</div>
          </section>)
  };

  return (
    <>
      <StoreHeader />
      <JsonLd data={organizationJsonLd()} />
      <JsonLd data={websiteJsonLd()} />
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

        {(editorial?.sections ?? ["hero","categories","featured","stories","daily"]).map(key=><Fragment key={key}>{sections[key]}</Fragment>)}

        <RecentlyViewedRail />

        <section className="service-strip" aria-label="Mağaza özellikleri">
          <div><strong>Aradığını bul</strong><small>Ürünleri kategori ve fiyata göre incele</small></div>
          <div><strong>Kararını kolaylaştır</strong><small>Ürünleri yan yana karşılaştır</small></div>
          <div><strong>Beğendiklerini sakla</strong><small>Favorilerine sonra yeniden dön</small></div>
          <div><strong>Siparişini takip et</strong><small>Detaylarına hesabından ulaş</small></div>
        </section>
      </main>
      <footer className="store-footer">
        <div><strong>{brand.name}</strong><span>Alışverişin her günü, {brand.name}</span></div>
        <nav aria-label="Alt menü"><a href="/yardim">Yardım</a><a href="#category-title">Kategoriler</a></nav>
      </footer>
    </>
  );
}
