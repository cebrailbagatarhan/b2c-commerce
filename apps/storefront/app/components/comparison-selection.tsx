"use client";

import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import Link from "next/link";

type Selection = { slug: string; name: string; categorySlug: string };
type Value = { items: Selection[]; ready: boolean; message: string; toggle: (product: Selection) => void; clear: () => void };
const Context = createContext<Value | null>(null);
const key = "29harf:comparison:v1";
function read(): Selection[] {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(key) ?? "[]");
    if (!Array.isArray(value) || value.length > 4) return [];
    const items = value.filter((x): x is Selection => !!x && typeof x.slug === "string" && /^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(x.slug) && x.slug.length <= 220 && typeof x.name === "string" && x.name.length <= 320 && typeof x.categorySlug === "string" && x.categorySlug.length <= 180);
    return new Set(items.map(x => x.slug)).size === items.length && new Set(items.map(x => x.categorySlug)).size <= 1 ? items : [];
  } catch { return []; }
}
export function ComparisonProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<Selection[]>([]);
  const [ready, setReady] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => {
    setItems(read()); setReady(true);
    const sync = (event: StorageEvent) => { if (event.key === key || event.key === null) setItems(read()); };
    window.addEventListener("storage", sync); return () => window.removeEventListener("storage", sync);
  }, []);
  function save(next: Selection[]) {
    setItems(next);
    try { localStorage.setItem(key, JSON.stringify(next)); } catch { /* Selection remains available in this tab. */ }
  }
  function toggle(product: Selection) {
    if (items.some(i => i.slug === product.slug)) { save(items.filter(i => i.slug !== product.slug)); setMessage("Ürün karşılaştırmadan çıkarıldı."); return; }
    if (items.length >= 4) { setMessage("En fazla 4 ürün karşılaştırabilirsiniz. Önce bir ürünü çıkarın."); return; }
    if (items.length && items[0].categorySlug !== product.categorySlug) { setMessage("Aynı kategoriden ürün seçin veya mevcut listeyi temizleyin."); return; }
    save([...items, product]); setMessage(`${product.name} karşılaştırmaya eklendi.`);
  }
  return <Context.Provider value={{ items, ready, message, toggle, clear: () => { save([]); setMessage("Karşılaştırma listesi temizlendi."); } }}>{children}</Context.Provider>;
}
export function useComparison() { const context = useContext(Context); if (!context) throw new Error("ComparisonProvider missing"); return context; }
export function comparisonHref(slugs: string[]) { const params = new URLSearchParams(); slugs.forEach(slug => params.append("urun", slug)); return `/karsilastir${params.size ? `?${params}` : ""}`; }
export function CompareButton({ product }: { product: Selection }) {
  const { items, ready, toggle } = useComparison(); const selected = items.some(i => i.slug === product.slug);
  return <button type="button" className="compare-button" disabled={!ready} aria-pressed={selected} aria-label={`${product.name}: ${selected ? "karşılaştırmadan çıkar" : "karşılaştırmaya ekle"}`} onClick={() => toggle(product)}>{selected ? "✓ Karşılaştırmada" : "+ Karşılaştır"}</button>;
}
export function DiscoveryNavigation() {
  const { items, message, clear } = useComparison();
  return <div className="discovery-navigation">
    <nav aria-label="Ürün keşfi"><Link href="/firsatlar">Haftanın fırsatları</Link><Link href={comparisonHref(items.map(i => i.slug))}>Karşılaştırma ({items.length}/4)</Link>{items.length > 0 && <button type="button" onClick={clear}>Listeyi temizle</button>}</nav>
    {items.length > 0 && <p className="comparison-selection-names">{items.map(i => i.name).join(" · ")}</p>}
    <p role="status" className="comparison-message">{message}</p>
  </div>;
}
