import { brand } from "@29harf/ui/brand";
import Link from "next/link";
import { StoreHeader } from "../components/store-header";
import { loadComparison } from "@/lib/discovery-data";
import { ComparisonTable } from "./comparison-table";
export const dynamic = "force-dynamic";
export const metadata = { title: `Ürün karşılaştırma | ${brand.name}`, robots: { index: false, follow: true } };
export default async function ComparisonPage({ searchParams }: { searchParams: Promise<{ urun?: string | string[] }> }) {
  const params = await searchParams, slugs = typeof params.urun === "string" ? [params.urun] : params.urun ?? [];
  let message = "", items: Awaited<ReturnType<typeof loadComparison>> = null;
  if (slugs.length < 2 || slugs.length > 4 || new Set(slugs).size !== slugs.length || slugs.some(s => s.length > 220 || !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(s))) message = "Karşılaştırmak için aynı kategoriden 2–4 farklı ürün seçin.";
  else { try { items = await loadComparison(slugs); if (!items) message = "Seçilen ürünlerden biri artık yayında değil. Listenizi güncelleyin."; } catch { message = "Karşılaştırma yüklenemedi. Ürünlerin aynı kategoride ve yayında olduğunu kontrol edip tekrar deneyin."; } }
  return <><StoreHeader /><main id="main-content" className="discovery-page"><h1>Ürün karşılaştırma</h1><p>Aynı kategorideki ürünleri yan yana incele. Fiyat ve stok, seçtiğin varyanta aittir.</p>
    {items ? <ComparisonTable items={items} demo={process.env.STOREFRONT_CATALOG_SOURCE === "fixture"} /> : <div className="discovery-empty"><p role="status">{message}</p><Link href="/arama">Ürün seçmeye git</Link></div>}
  </main></>;
}
