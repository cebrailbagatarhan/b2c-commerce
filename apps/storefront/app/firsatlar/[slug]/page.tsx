import type { Metadata } from "next";
import Link from "next/link";
import { slugCanonicalUrl, truncate } from "@/lib/seo";
import { notFound } from "next/navigation";
import { StoreHeader } from "../../components/store-header";
import { StoreProductCard } from "../../components/store-product-card";
import { loadProductRatings } from "@/lib/product-rating-server";
import { loadCollection, campaignDate, discoveryPage } from "@/lib/discovery-data";
export const dynamic = "force-dynamic";
export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const result = await loadCollection(slug, 0);
  if (!result) return { title: "Koleksiyon bulunamadı", robots: { index: false, follow: false } };
  const canonical = slugCanonicalUrl("firsatlar", slug);
  const description = truncate(result.collection.bannerText) || undefined;
  return {
    title: result.collection.name,
    description,
    ...(canonical ? { alternates: { canonical } } : {}),
    openGraph: { type: "website", title: result.collection.name, description, ...(canonical ? { url: canonical } : {}) },
    // Fixture/demo collections are never indexable.
    ...(result.demo ? { robots: { index: false, follow: false } } : {}),
  };
}
export default async function CollectionDetail({ params, searchParams }: { params: Promise<{ slug: string }>; searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const { slug } = await params, page = discoveryPage((await searchParams).sayfa);
  const result = await loadCollection(slug, page); if (!result) notFound();
  const c = result.collection;
  const ratings = await loadProductRatings(result.items);
  return <><StoreHeader /><main id="main-content" className="discovery-page">
    <Link href="/firsatlar">← Tüm koleksiyonlar</Link>
    <header className="collection-hero"><span>{c.phase === "UPCOMING" ? "Yakında başlıyor" : "Güncel koleksiyon"}</span><h1>{c.name}</h1><p>{c.bannerText}</p><p>{campaignDate(c.startsAt)} — {campaignDate(c.endsAt)} · Türkiye saati</p></header>
    {result.demo && <p className="discovery-note">Demo koleksiyon; gerçek kampanya değildir.</p>}
    {c.phase === "UPCOMING" ? <p className="discovery-note">Kampanya henüz başlamadı. Aşağıdaki fiyatlar güncel katalog fiyatlarıdır; başlangıç gününün fiyat garantisi değildir.</p> : c.couponCode ? <p className="discovery-note">Kupon: <strong>{c.couponCode}</strong> · {c.discountType === "PERCENT" ? `%${c.discountValue}` : `${c.discountValue} TL`} indirim. Kuponu sepette uygulayın; koşullar ve kullanım hakkı sipariş sırasında doğrulanır. Kart fiyatları kupon öncesidir.</p> : <p className="discovery-note">Bu koleksiyondaki ürünlerin güncel katalog fiyatları gösterilir.</p>}
    <h2>Koleksiyon ürünleri <small>({result.totalItems})</small></h2>
    <div className="collection-products">{result.items.map(product => <StoreProductCard key={product.id} product={product} ratings={ratings} />)}</div>
    {!result.items.length && <p>Bu sayfada yayında ürün bulunmuyor.</p>}
    <nav className="collection-tabs" aria-label="Ürün sayfaları">{page > 0 && <Link href={`?sayfa=${page-1}`}>Önceki</Link>}{page+1 < result.totalPages && <Link href={`?sayfa=${page+1}`}>Sonraki</Link>}</nav>
  </main></>;
}
