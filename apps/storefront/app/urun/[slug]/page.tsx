import { brand } from "@29harf/ui/brand";
import { loadProductRatings } from "@/lib/product-rating-server";
import { cache } from "react";
import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { JsonLd } from "@/app/components/json-ld";
import { absoluteUrl, breadcrumbJsonLd, encodeSlug, metaDescription, metaTitle, slugCanonicalUrl, productJsonLd } from "@/lib/seo";
import { StoreHeader } from "@/app/components/store-header";
import { StoreProductCard } from "@/app/components/store-product-card";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { ProductPurchasePanel } from "./purchase-panel";
import { loadActiveCampaigns, loadProductCatalog, loadProductPromotions } from "@/lib/catalog-data";
import { PromotionBadges } from "@/app/components/promotion-badges";
import { ProductGallery } from "./product-gallery";
import { DeliveryInfo } from "@/app/components/delivery-info";
import { ShareButtons } from "@/app/components/share-buttons";
import { RecentlyViewedRail } from "@/app/components/recently-viewed-rail";
import { ProductQuestions } from "@/app/components/product-questions";
import { ProductReviews } from "@/app/components/product-reviews";
import { loadPublicReviews, ratingForSeo } from "@/lib/product-review-data";
import { ComplementaryRail } from "@/app/components/complementary-rail";
import { AlsoBoughtShelf } from "@/app/components/also-bought-shelf";

export const dynamic = "force-dynamic";

const getCatalog = cache(loadProductCatalog);

export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const catalog = await getCatalog(slug);
  // Missing products redirect to search: emit no canonical and keep them out of the index.
  if (!catalog) return { title: "Ürün bulunamadı", robots: { index: false, follow: false } };
  const { product } = catalog;
  const canonical = slugCanonicalUrl("urun", product.slug);
  const image = absoluteUrl(product.imageUrl);
  const title = metaTitle(product.name);
  const description = metaDescription(product.shortDescription, `${product.name} ${brand.name} sayfasında. Güncel fiyat, stok durumu ve teslimat bilgisini inceleyin.`);
  return {
    title,
    description,
    ...(canonical ? { alternates: { canonical } } : {}),
    openGraph: {
      type: "website",
      title,
      description,
      ...(canonical ? { url: canonical } : {}),
      ...(image ? { images: [{ url: image, alt: product.imageAlt ?? product.name }] } : {}),
    },
    twitter: { card: image ? "summary_large_image" : "summary", title, description, ...(image ? { images: [image] } : {}) },
  };
}


export default async function ProductPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams?: Promise<{ sku?: string }>;
}) {
  const [{ slug }, query] = await Promise.all([params, searchParams ?? Promise.resolve<{ sku?: string }>({})]);
  const catalog = await getCatalog(slug);
  if (!catalog) redirect(`/arama?q=${encodeURIComponent(slug)}`);

  const { product, category, related } = catalog;
  const [campaigns, promotionBadges, reviews, ratings] = await Promise.all([
    loadActiveCampaigns({ category: product.categorySlug, product: product.slug }),
    loadProductPromotions(product.slug),
    catalog.source === "api" ? loadPublicReviews(product.slug) : Promise.resolve(null),
    loadProductRatings(related),
  ]);

  return (
    <>
      <StoreHeader />
      {catalog.source === "api" && (
        <>
          <JsonLd data={productJsonLd({
            slug: product.slug, name: product.name, shortDescription: product.shortDescription, brand: product.brand,
            imageUrls: (product.images ?? []).map((image) => absoluteUrl(image.url)).filter((url): url is string => !!url),
            variants: product.variants ?? [],
          }, process.env, ratingForSeo(reviews))} />
          <JsonLd data={breadcrumbJsonLd([
            { name: "Ana sayfa", path: "/" },
            ...(category ? [{ name: category.name, path: `/kategori/${category.slug}` }] : []),
            { name: product.name, path: `/urun/${product.slug}` },
          ])} />
        </>
      )}
      <main id="main-content" className="product-page">
        <div className="storefront__notice">
          <strong>{"Test mağazası"}</strong>
          <span>{catalog.source === "api" ? "Bu ortamda alışveriş akışını deneyebilirsiniz; gerçek ödeme alınmaz." : "Bu ürün, fiyat ve özellikler sentetik demo veridir."}</span>
        </div>
        <CampaignStrip campaigns={campaigns} />
        <PromotionBadges badges={promotionBadges} />
        <nav className="breadcrumbs" aria-label="Breadcrumb">
          <a href="/">Ana sayfa</a><span>/</span>
          {category ? <a href={`/kategori/${category.slug}`}>{category.name}</a> : <span>Katalog</span>}
          <span>/</span><span>{product.name}</span>
        </nav>

        <section className="product-detail">
          <ProductGallery product={product} />
          <ProductPurchasePanel key={product.slug} product={product} initialSku={query?.sku}>
            <DeliveryInfo />
            <ShareButtons title={product.name} path={`/urun/${encodeSlug(product.slug)}`} canonical={slugCanonicalUrl("urun", product.slug)} />
          </ProductPurchasePanel>
        </section>

        <section className="product-specs">
          <div>
            <span>Ürün detayları</span>
            <h2>Karar vermeyi kolaylaştıran net bilgi.</h2>
            <p>{product.shortDescription}</p>
          </div>
          <dl>
            {product.features.map((feature, index) => <div key={feature}><dt>Özellik {String(index + 1).padStart(2, "0")}</dt><dd>{feature}</dd></div>)}
            <div><dt>Satıcı</dt><dd>{brand.name}</dd></div>
          </dl>
        </section>

        {catalog.source === "api" && <ProductReviews slug={product.slug} page={reviews} />}

        {catalog.source === "api" && <ProductQuestions slug={product.slug} />}

        {catalog.source === "api" && <ComplementaryRail slug={product.slug} />}

        {/* Curated products come first; the co-purchase shelf never repeats them (the API leaves them out).
            STOREFRONT_ALSO_BOUGHT_FIXTURE=1 is only for the mock-API browser tests that run on fixture products. */}
        {(catalog.source === "api" || process.env.STOREFRONT_ALSO_BOUGHT_FIXTURE === "1") && <AlsoBoughtShelf slug={product.slug} />}

        {related.length > 0 && (
          <section className="market-section" aria-labelledby="related-title">
            <div className="market-section__title"><div><span>Aynı kategoriden</span><h2 id="related-title">Bunlara da göz at</h2></div></div>
            <div className="product-rail product-rail--related">{related.map((item) => <StoreProductCard product={item} ratings={ratings} key={item.id} />)}</div>
          </section>
        )}

        <RecentlyViewedRail recordSlug={product.slug} />
      </main>
    </>
  );
}
