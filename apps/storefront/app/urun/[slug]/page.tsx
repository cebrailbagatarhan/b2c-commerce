import { notFound } from "next/navigation";
import { StoreHeader } from "@/app/components/store-header";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { StoreProductCard } from "@/app/components/store-product-card";
import { ProductPurchasePanel } from "./purchase-panel";
import { getCategory, getProduct, products } from "@/lib/demo-catalog";

export function generateStaticParams() {
  return products.map((product) => ({ slug: product.slug }));
}

export default async function ProductPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const product = getProduct(slug);
  if (!product) notFound();
  const category = getCategory(product.categorySlug);
  const related = products.filter((item) => item.categorySlug === product.categorySlug && item.id !== product.id).slice(0, 4);

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="product-page">
        <div className="storefront__notice"><strong>Test mağazası</strong><span>Bu ürün, fiyat ve özellikler sentetik demo veridir.</span></div>
        <nav className="breadcrumbs" aria-label="Breadcrumb">
          <a href="/">Ana sayfa</a><span>/</span>
          <a href={`/kategori/${category?.slug}`}>{category?.name}</a><span>/</span><span>{product.name}</span>
        </nav>

        <section className="product-detail">
          <div className="product-gallery">
            <div className="product-gallery__main"><DemoProductVisual kind={product.visual} tone={product.tone} /></div>
            <div className="product-gallery__thumbs" aria-label="Ürün görsel önizlemeleri">
              {[product.tone, "sand", "ice"].map((tone, index) => <button type="button" aria-label={`Görsel ${index + 1}`} key={tone + index}><DemoProductVisual kind={product.visual} tone={tone} compact /></button>)}
            </div>
          </div>
          <ProductPurchasePanel product={product} />
        </section>

        <section className="product-specs">
          <div>
            <span>Ürün detayları</span>
            <h2>Karar vermeyi kolaylaştıran net bilgi.</h2>
            <p>Gerçek katalog bağlantısında açıklama, teknik özellik, varyant ve teslimat bilgileri API'den gelecek.</p>
          </div>
          <dl>
            {product.features.map((feature, index) => <div key={feature}><dt>Özellik {String(index + 1).padStart(2, "0")}</dt><dd>{feature}</dd></div>)}
            <div><dt>Satıcı</dt><dd>29 Harf AVM</dd></div>
            <div><dt>Veri durumu</dt><dd>Sentetik demo fixture</dd></div>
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
