import { redirect } from "next/navigation";
import { StoreHeader } from "@/app/components/store-header";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { StoreProductCard } from "@/app/components/store-product-card";
import { ProductPurchasePanel } from "./purchase-panel";
import { loadProductCatalog } from "@/lib/catalog-data";
import type { DemoProduct } from "@/lib/demo-catalog";

export const dynamic = "force-dynamic";

function ProductVisual({ product, imageUrl, alt }: { product: DemoProduct; imageUrl?: string; alt?: string }) {
  if (imageUrl) {
    return <img className="product-api-image" src={imageUrl} alt={alt ?? product.name} />;
  }
  return <DemoProductVisual kind={product.visual} tone={product.tone} />;
}

export default async function ProductPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const catalog = await loadProductCatalog(slug);
  if (!catalog) redirect(`/arama?q=${encodeURIComponent(slug)}`);

  const { product, category, related } = catalog;
  const gallery = product.images?.length ? product.images : [{ url: product.imageUrl, altText: product.imageAlt }];

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="product-page">
        <div className="storefront__notice">
          <strong>{catalog.source === "api" ? "Backend katalog API" : "Test mağazası"}</strong>
          <span>{catalog.source === "api" ? "Bu ürün PostgreSQL catalog projection üzerinden sunuluyor; gerçek ERP kabulü N06 bekliyor." : "Bu ürün, fiyat ve özellikler sentetik demo veridir."}</span>
        </div>
        <nav className="breadcrumbs" aria-label="Breadcrumb">
          <a href="/">Ana sayfa</a><span>/</span>
          {category ? <a href={`/kategori/${category.slug}`}>{category.name}</a> : <span>Katalog</span>}
          <span>/</span><span>{product.name}</span>
        </nav>

        <section className="product-detail">
          <div className="product-gallery">
            <div className="product-gallery__main">
              <ProductVisual product={product} imageUrl={gallery[0]?.url} alt={gallery[0]?.altText} />
            </div>
            <div className="product-gallery__thumbs" aria-label="Ürün görsel önizlemeleri">
              {(gallery[0]?.url ? gallery : [undefined, undefined, undefined]).slice(0, 3).map((image, index) => (
                <button type="button" aria-label={`Görsel ${index + 1}`} key={image?.url ?? index}>
                  <ProductVisual product={product} imageUrl={image?.url} alt={image?.altText} />
                </button>
              ))}
            </div>
          </div>
          <ProductPurchasePanel product={product} />
        </section>

        <section className="product-specs">
          <div>
            <span>Ürün detayları</span>
            <h2>Karar vermeyi kolaylaştıran net bilgi.</h2>
            <p>{catalog.source === "api" ? "Açıklama, fiyat ve varyant bilgileri public commerce API'den sunuluyor." : "Gerçek katalog bağlantısında açıklama, teknik özellik, varyant ve teslimat bilgileri API'den gelecek."}</p>
          </div>
          <dl>
            {product.features.map((feature, index) => <div key={feature}><dt>Özellik {String(index + 1).padStart(2, "0")}</dt><dd>{feature}</dd></div>)}
            <div><dt>Satıcı</dt><dd>29 Harf AVM</dd></div>
            <div><dt>Veri durumu</dt><dd>{catalog.source === "api" ? "PostgreSQL catalog projection" : "Sentetik demo fixture"}</dd></div>
          </dl>
        </section>

        {related.length > 0 && (
          <section className="market-section" aria-labelledby="related-title">
            <div className="market-section__title"><div><span>Aynı kategoriden</span><h2 id="related-title">Bunlara da göz at</h2></div></div>
            <div className="product-rail product-rail--related">{related.map((item) => <StoreProductCard product={item} key={item.id} />)}</div>
          </section>
        )}
      </main>
    </>
  );
}
