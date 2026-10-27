"use client";

import { useState, type FormEvent } from "react";
import { adminGet, adminRequest, type AdminProductPage } from "../../lib/admin-client";
import { MAX_COMPLEMENTARY, addLink, moveLink, removeLink, sameOrder, type ComplementaryLink } from "../../lib/complementary-links";

const publicationLabel: Record<string, string> = { DRAFT: "Taslak", PUBLISHED: "Yayında", ARCHIVED: "Arşiv" };

/**
 * Admin-curated "Bununla birlikte kullanılır" list for one product. Staff pick the products by hand
 * (search, add, reorder, remove); the whole ordered list is saved at once and audited by the API.
 * Nothing is inferred from customer behaviour. Loaded only when the section is opened.
 */
export function ComplementaryLinksEditor({ productId }: { productId: number }) {
  const [saved, setSaved] = useState<ComplementaryLink[] | null>(null);
  const [links, setLinks] = useState<ComplementaryLink[]>([]);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [status, setStatus] = useState("");
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<ComplementaryLink[] | null>(null);
  const [searching, setSearching] = useState(false);

  const dirty = saved !== null && !sameOrder(saved, links);

  async function load() {
    setLoading(true);
    setError("");
    try {
      const items = await adminGet<ComplementaryLink[]>(`catalog/products/${productId}/complementary`);
      setSaved(items);
      setLinks(items);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : "Tamamlayıcı ürünler yüklenemedi.");
    } finally {
      setLoading(false);
    }
  }

  async function search(event: FormEvent) {
    event.preventDefault();
    const text = query.trim();
    if (text.length < 2) { setResults(null); setError("Aramak için en az 2 karakter yaz."); return; }
    setSearching(true);
    setError("");
    try {
      const page = await adminGet<AdminProductPage>(`catalog/products/search?q=${encodeURIComponent(text)}&page=0&size=8`);
      setResults(page.items.map(item => ({
        productId: item.id, slug: item.slug, name: item.name,
        publicationStatus: item.publicationStatus, active: item.active, position: 0,
        visibleOnStore: item.active && item.publicationStatus === "PUBLISHED",
      })));
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : "Ürün araması yapılamadı.");
    } finally {
      setSearching(false);
    }
  }

  function add(item: ComplementaryLink) {
    const next = addLink(links, item, productId);
    if (next === links) {
      setError(links.length >= MAX_COMPLEMENTARY
        ? `En fazla ${MAX_COMPLEMENTARY} tamamlayıcı ürün ekleyebilirsin.`
        : "Bu ürün zaten listede ya da ürünün kendisi.");
      return;
    }
    setError("");
    setLinks(next);
  }

  async function save() {
    setBusy(true);
    setError("");
    setStatus("");
    try {
      const items = await adminRequest<ComplementaryLink[]>(
        `catalog/products/${productId}/complementary`, "PUT", { productIds: links.map(link => link.productId) });
      setSaved(items);
      setLinks(items);
      setStatus("Tamamlayıcı ürünler kaydedildi.");
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : "Tamamlayıcı ürünler kaydedilemedi.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <details className="catalog-codes" onToggle={event => { if ((event.currentTarget as HTMLDetailsElement).open && saved === null && !loading) void load(); }}>
      <summary>Bununla birlikte kullanılır ({saved === null ? "—" : links.length})</summary>
      <p className="admin-note">
        Ürün sayfasında “Bununla birlikte kullanılır” bölümünde gösterilecek en fazla {MAX_COMPLEMENTARY} ürünü sen seçersin; otomatik öneri yoktur.
        Yalnızca yayında, görünür ve fiyatı olan ürünler müşteriye gösterilir.
      </p>
      {loading && <p role="status">Tamamlayıcı ürünler yükleniyor…</p>}
      {error && <p role="alert">{error}</p>}
      {status && <p role="status">{status}</p>}
      {saved !== null && <>
        <ol className="complementary-list">
          {links.map((link, index) => <li key={link.productId}>
            <strong>{link.name}</strong>
            <small> · {link.slug} · {publicationLabel[link.publicationStatus] ?? link.publicationStatus}{link.visibleOnStore ? "" : " · mağazada görünmüyor"}</small>
            <span className="table-actions">
              <button type="button" className="table-action" disabled={index === 0 || busy} aria-label={`Yukarı taşı: ${link.name}`} onClick={() => setLinks(moveLink(links, index, -1))}>Yukarı</button>
              <button type="button" className="table-action" disabled={index === links.length - 1 || busy} aria-label={`Aşağı taşı: ${link.name}`} onClick={() => setLinks(moveLink(links, index, 1))}>Aşağı</button>
              <button type="button" className="table-action" disabled={busy} aria-label={`Listeden çıkar: ${link.name}`} onClick={() => setLinks(removeLink(links, link.productId))}>Çıkar</button>
            </span>
          </li>)}
          {links.length === 0 && <li>Henüz tamamlayıcı ürün seçilmedi; ürün sayfasında bu bölüm gösterilmez.</li>}
        </ol>
        <form onSubmit={event => void search(event)} className="admin-toolbar">
          <label>Birlikte kullanılacak ürünü ara
            <input value={query} onChange={event => setQuery(event.target.value)} placeholder="Ad, SKU veya barkod" />
          </label>
          <button type="submit" className="table-action" disabled={searching}>{searching ? "Aranıyor…" : "Ürünleri bul"}</button>
        </form>
        {results !== null && <ul className="complementary-results" aria-label="Arama sonuçları">
          {results.map(item => <li key={item.productId}>
            <span>{item.name} <small>· {item.slug}</small></span>
            <button type="button" className="table-action" disabled={busy} aria-label={`Listeye ekle: ${item.name}`} onClick={() => add(item)}>Ekle</button>
          </li>)}
          {results.length === 0 && <li>Eşleşen ürün bulunamadı.</li>}
        </ul>}
        <p>
          <button type="button" className="primary-action" disabled={!dirty || busy} onClick={() => void save()}>{busy ? "Kaydediliyor…" : "Tamamlayıcı ürünleri kaydet"}</button>
        </p>
      </>}
    </details>
  );
}
