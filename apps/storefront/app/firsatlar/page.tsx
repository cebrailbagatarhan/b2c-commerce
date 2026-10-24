import { brand } from "@29harf/ui/brand";
import { canonicalUrl } from "@/lib/seo";
import Link from "next/link";
import { StoreHeader } from "../components/store-header";
import { loadCollections, campaignDate, discoveryPage } from "@/lib/discovery-data";
export const dynamic = "force-dynamic";
export const metadata = { title: "Haftanın fırsatları", ...(canonicalUrl("/firsatlar") ? { alternates: { canonical: canonicalUrl("/firsatlar")! } } : {}) };
export default async function CollectionsPage({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const params = await searchParams, phase = params.donem === "yakinda" ? "UPCOMING" : "CURRENT", page = discoveryPage(params.sayfa);
  const result = await loadCollections(phase, page);
  const href = (p: number) => `/firsatlar?donem=${phase === "UPCOMING" ? "yakinda" : "guncel"}&sayfa=${p}`;
  return <><StoreHeader /><main id="main-content" className="discovery-page">
    <header className="collection-hero"><span>{brand.name} seçkileri</span><h1>Haftanın fırsatları</h1><p>Güncel koleksiyonları keşfet, yaklaşan kampanyaları takip et.</p></header>
    {process.env.STOREFRONT_CATALOG_SOURCE === "fixture" && <p className="discovery-note">Demo koleksiyonlar; gerçek kampanya veya indirim değildir.</p>}
    <nav className="collection-tabs" aria-label="Kampanya dönemi"><Link href="/firsatlar" aria-current={phase === "CURRENT" ? "page" : undefined}>Güncel fırsatlar</Link><Link href="/firsatlar?donem=yakinda" aria-current={phase === "UPCOMING" ? "page" : undefined}>Yakında · 7 gün</Link></nav>
    <p>{result.totalItems} koleksiyon · Tarihler Türkiye saatidir.</p>
    <div className="collection-grid">{result.items.map(c => <article className="collection-card" key={c.slug}>
      <span>{c.phase === "UPCOMING" ? "Yakında başlıyor" : "Şimdi keşfet"}</span><h2><Link href={`/firsatlar/${c.slug}`}>{c.name}</Link></h2><p>{c.bannerText}</p>
      <dl><div><dt>Başlangıç</dt><dd>{campaignDate(c.startsAt)}</dd></div><div><dt>Bitiş</dt><dd>{campaignDate(c.endsAt)}</dd></div></dl>
      <Link className="collection-link" href={`/firsatlar/${c.slug}`}>Ürünleri incele →</Link>
    </article>)}</div>
    {!result.items.length && <div className="discovery-empty"><h2>{phase === "UPCOMING" ? "Yakında başlayacak koleksiyon yok" : "Bu sayfada güncel koleksiyon yok"}</h2><p>Yeni seçkiler için tekrar uğrayabilirsin.</p><Link href="/arama">Tüm ürünleri keşfet</Link></div>}
    <nav className="collection-tabs" aria-label="Koleksiyon sayfaları">{page > 0 && <Link href={href(page-1)}>Önceki</Link>}{(page+1)*24 < result.totalItems && <Link href={href(page+1)}>Sonraki</Link>}</nav>
  </main></>;
}
