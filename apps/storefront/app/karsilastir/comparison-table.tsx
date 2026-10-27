"use client";
import { useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import type { ComparisonItem } from "@/lib/discovery-data";
import { comparisonHref, useComparison } from "../components/comparison-selection";

export function ComparisonTable({ items, demo }: { items: ComparisonItem[]; demo: boolean }) {
  const [variants, setVariants] = useState<Record<string, string>>({});
  const [onlyDifferent, setOnlyDifferent] = useState(false);
  const router = useRouter(); const selection = useComparison();
  const chosen = items.map(({ product: p }) => p.variants.find(v => v.variantKey === variants[p.slug]) ?? p.variants[0]);
  const money = (value: number | null | undefined) => value == null ? "Belirtilmemiş" : new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value);
  const attributes = new Map(items.flatMap(item => item.attributes.map(a => [a.code, a.name] as const)));
  const options = new Set(chosen.flatMap(v => v?.options.map(o => o.attributeCode) ?? []));
  const rows: { key: string; label: string; values: string[] }[] = [
    { key: "brand", label: "Marka", values: items.map(i => i.product.brand ?? "Belirtilmemiş") },
    { key: "price", label: "Fiyat (KDV dahil)", values: chosen.map(v => money(v?.publicPrice)) },
    { key: "stock", label: "Stok durumu", values: chosen.map(v => demo ? "Demo — doğrulanmadı" : v && v.stockQuantity > 0 ? "Stokta" : "Tükendi") },
    { key: "sku", label: "Ürün kodu (SKU)", values: chosen.map(v => v?.skuCode ?? "Belirtilmemiş") },
    { key: "description", label: "Açıklama", values: items.map(i => i.product.description || "Belirtilmemiş") },
    ...[...attributes].map(([code, name]) => ({ key: `attribute:${code}`, label: name, values: items.map(i => i.attributes.find(a => a.code === code)?.value ?? "Belirtilmemiş") })),
    ...[...options].map(code => ({ key: `option:${code}`, label: `Varyant · ${code}`, values: chosen.map(v => v?.options.filter(o => o.attributeCode === code).map(o => o.label).join(", ") || "Belirtilmemiş") })),
  ];
  const visible = rows.filter(row => !onlyDifferent || new Set(row.values).size > 1);
  function remove(slug: string) { const saved = selection.items.find(i => i.slug === slug); if (saved) selection.toggle(saved); router.replace(comparisonHref(items.filter(i => i.product.slug !== slug).map(i => i.product.slug))); }
  return <>
    {demo && <p className="discovery-note">Demo ürün ve fiyatlar; gerçek stok bilgisi değildir.</p>}
    <div className="comparison-controls"><label><input type="checkbox" checked={onlyDifferent} onChange={e => setOnlyDifferent(e.target.checked)} /> Yalnız farkları göster</label><button type="button" onClick={() => router.refresh()}>Fiyat ve stoğu yenile</button></div>
    <p className="discovery-note">Ölçüler ve özellikler kayıtlı halleriyle gösterilir; eksik değerler tahmin edilmez. Kupon indirimi sepette hesaplanır. Kesin stok ve tutar sipariş sırasında yeniden doğrulanır.</p>
    <div className="comparison-scroll" role="region" aria-label="Ürün karşılaştırma tablosu, yatay kaydırılabilir" tabIndex={0}>
      <table className="comparison-table"><caption>Seçilen ürünlerin fiyat ve özellikleri</caption><thead><tr><th scope="col">Özellik</th>{items.map(({ product: p }, i) => <th scope="col" key={p.slug}><Link href={`/urun/${p.slug}`}>{p.name}</Link><label><span>Varyant · {p.name}</span><select aria-label={`Varyant · ${p.name}`} value={chosen[i]?.variantKey ?? ""} onChange={e => setVariants({ ...variants, [p.slug]: e.target.value })}>{p.variants.map(v => <option key={v.variantKey} value={v.variantKey}>{v.options.map(o => o.label).join(" / ") || v.skuCode} · {money(v.publicPrice)}</option>)}</select></label><button type="button" onClick={() => remove(p.slug)} aria-label={`${p.name} karşılaştırmadan çıkar`}>Çıkar</button></th>)}</tr></thead>
      <tbody>{visible.map(row => <tr key={row.key}><th scope="row">{row.label}</th>{row.values.map((value, i) => <td key={items[i].product.slug}>{value}</td>)}</tr>)}</tbody></table>
    </div>{!visible.length && <p>Gösterilecek farklı özellik bulunamadı.</p>}
  </>;
}
