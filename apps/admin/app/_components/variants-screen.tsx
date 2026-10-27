"use client";

import Link from "next/link";
import { VariantCreator } from "./variant-creator";
import { useEffect, useState, type FormEvent } from "react";
import { adminGet, adminRequest } from "../../lib/admin-client";
import { isPackagedUnit, saleUnits, unitLabel, type SaleUnit, type Variant, type VariantPage } from "../../lib/variants";

type Form = { skuCode: string; barcode: string; publicPrice: string; stockQuantity: string; vatRate: string; active: boolean; saleUnit: SaleUnit; packageQuantity: string };
const formFor = (v: Variant): Form => ({
  skuCode: v.skuCode, barcode: v.barcode ?? "", publicPrice: v.publicPrice === null ? "" : String(v.publicPrice),
  stockQuantity: String(v.stockQuantity), vatRate: String(v.vatRate), active: v.active,
  saleUnit: v.saleUnit ?? "ADET", packageQuantity: String(v.packageQuantity ?? 1),
});
const money = (value: number | null) => value === null ? "Fiyat yok" : new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value);

export function VariantsScreen({ productId }: { productId: string }) {
  const [data, setData] = useState<VariantPage | null>(null);
  const [query, setQuery] = useState(""); const [state, setState] = useState("ALL");
  const [filter, setFilter] = useState({ q: "", state: "ALL" });
  const [page, setPage] = useState(0); const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true); const [listError, setListError] = useState("");
  const [selected, setSelected] = useState<Variant | null>(null); const [form, setForm] = useState<Form | null>(null);
  const [busy, setBusy] = useState(false); const [message, setMessage] = useState(""); const [conflict, setConflict] = useState(false);
  const dirty = selected !== null && form !== null && JSON.stringify(formFor(selected)) !== JSON.stringify(form);
  const editable = selected?.sourceKind === "ADMIN" && data?.product.sourceKind === "ADMIN";
  const path = `catalog/products/${productId}/variants`;

  useEffect(() => {
    const controller = new AbortController(); setLoading(true); setListError("");
    const params = new URLSearchParams({ ...filter, page: String(page), size: "25" });
    void adminGet<VariantPage>(`${path}?${params}`, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(error => { if (!controller.signal.aborted) setListError(error instanceof Error ? error.message : "Varyantlar yüklenemedi."); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [path, filter, page, revision]);

  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = ""; };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  useEffect(() => {
    if (selected) document.getElementById("variant-editor-title")?.focus();
  }, [selected?.id]);

  function choose(variant: Variant) { setSelected(variant); setForm(formFor(variant)); setMessage(""); setConflict(false); }
  function search(event: FormEvent<HTMLFormElement>) { event.preventDefault(); setPage(0); setFilter({ q: query.trim(), state }); }
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (!selected || !form || !editable || busy) return;
    setBusy(true); setMessage(""); setConflict(false);
    try {
      const updated = await adminRequest<Variant>(`${path}/${selected.id}`, "PUT", {
        version: selected.version, skuCode: form.skuCode, barcode: form.barcode,
        publicPrice: form.publicPrice === "" ? null : Number(form.publicPrice),
        stockQuantity: Number(form.stockQuantity), vatRate: Number(form.vatRate), active: form.active,
        saleUnit: form.saleUnit, packageQuantity: isPackagedUnit(form.saleUnit) ? Number(form.packageQuantity) : 1,
      });
      setSelected(updated); setForm(formFor(updated)); setRevision(value => value + 1);
      setMessage(updated.active ? "Varyant kaydedildi." : "Varyant pasife alındı. Geçmiş siparişler korunur.");
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Varyant kaydedilemedi.");
      setConflict((error as { status?: number }).status === 409);
    } finally { setBusy(false); }
  }
  async function reloadSelected() {
    if (!selected || busy) return; setBusy(true);
    try { choose(await adminGet<Variant>(`${path}/${selected.id}`)); setRevision(value => value + 1); setMessage("Güncel kayıt yüklendi; değişikliklerinizi yeniden girin."); }
    catch (error) { setMessage(error instanceof Error ? error.message : "Güncel kayıt yüklenemedi."); }
    finally { setBusy(false); }
  }

  return <div className="variant-workspace">
    <Link href="/urunler">← Ürünlere dön</Link>
    {data && data.items.length > 0 && <p><Link className="table-action" href={`/etiketler?productIds=${data.product.id}`}>Tüm varyantlar için barkod etiketi</Link></p>}
    <div className="admin-page-heading"><h1>Varyantlar</h1><p>{data?.product.name ?? "Ürünün SKU ve barkod kayıtları"}</p></div>
    <p className="admin-note">Her satır ayrı bir SKU’dur. Manuel kayıtları düzenleyebilir, silmeden pasife alabilirsiniz. Netsis kayıtları salt okunurdur. Seçenek kombinasyonu sonradan değiştirilmez; yanlış kombinasyon için yeni varyant oluşturup eskisini pasife alın.</p>
    {message && <p className="admin-alert" role="status">{message}</p>}
    {selected && form && <section className="admin-section variant-editor" aria-label="Varyant düzenleyici">
      <h2 id="variant-editor-title" tabIndex={-1}>{selected.skuCode}</h2><p>{selected.options || selected.variantKey} · Satış birimi: {unitLabel(selected.saleUnit, selected.packageQuantity)}</p>
      {!editable && <p className="admin-note">Bu varyant Netsis tarafından yönetiliyor. Değişiklik için ERP kaynağını kullanın.</p>}
      <form onSubmit={save} className="admin-form">
        <fieldset disabled={busy || !editable}>
          <div className="form-grid">
            <label>Varyant SKU<input required maxLength={96} value={form.skuCode} onChange={e => setForm({ ...form, skuCode: e.target.value })} /></label>
            <label>Varyant barkodu<input maxLength={96} autoComplete="off" value={form.barcode} onChange={e => setForm({ ...form, barcode: e.target.value })} /></label>
            <label>Varyant satış fiyatı<input type="number" min="0" max="999999999999.99" step="0.01" value={form.publicPrice} onChange={e => setForm({ ...form, publicPrice: e.target.value })} /></label>
            <label>Varyant stok miktarı<input required type="number" min="0" max="99999999999.999" step="0.001" value={form.stockQuantity} onChange={e => setForm({ ...form, stockQuantity: e.target.value })} /></label>
            <label>Varyant KDV yüzdesi<input required type="number" min="0" max="100" step="0.01" value={form.vatRate} onChange={e => setForm({ ...form, vatRate: e.target.value })} /></label>
            <label>Satış birimi<select value={form.saleUnit} onChange={e => setForm({ ...form, saleUnit: e.target.value as SaleUnit, packageQuantity: isPackagedUnit(e.target.value) ? form.packageQuantity : "1" })}>
              {saleUnits.map(unit => <option key={unit.value} value={unit.value}>{unit.label}</option>)}</select></label>
            <label>Paket adedi<input required type="number" min="0.001" max="99999999999.999" step="0.001" disabled={!isPackagedUnit(form.saleUnit)} value={form.packageQuantity} onChange={e => setForm({ ...form, packageQuantity: e.target.value })} /></label>
            <label className="check-row"><input type="checkbox" checked={form.active} onChange={e => setForm({ ...form, active: e.target.checked })} /> Varyant aktif</label>
          </div>
          <p className="admin-note">Paket adedi yalnız kutu, paket ve koli için girilir (örnek: kutu + 12 = 12&apos;li kutu). Aynı barkod iki farklı paket içeriğine bağlanamaz; çakışma 409 ile reddedilir.</p>
          <p className="admin-note">Barkodun baştaki sıfırları korunur. Fiyat boşsa varyant mağazada görünmez. Stok fiziksel miktardır; rezervasyonlar ayrıca düşülür. Pasife alma yeni satışları durdurur, mevcut siparişleri iptal etmez.</p>
          <button className="primary-action" disabled={!dirty} type="submit">{busy ? "Kaydediliyor…" : "Varyantı kaydet"}</button>
        </fieldset>
        {dirty && <p>Kaydedilmemiş değişiklikler var.</p>}
        {conflict && <button type="button" className="table-action" disabled={busy} onClick={() => void reloadSelected()}>Düzenlemeyi bırak ve güncel kaydı yükle</button>}
        <button type="button" className="table-action" disabled={busy} onClick={() => { setSelected(null); setForm(null); setMessage(""); setConflict(false); }}>{dirty ? "Değişiklikleri bırak ve kapat" : "Düzenleyiciyi kapat"}</button>
      </form>
    </section>}
    {data?.product.sourceKind === "ADMIN" && <VariantCreator productId={productId} disabled={busy || dirty} onCreated={variant => { choose(variant); setRevision(value => value + 1); }} />}
    <section className="admin-section">
      <form className="ops-filters" aria-label="Varyant filtreleri" onSubmit={search}>
        <label>SKU, barkod veya varyant ara<input type="search" maxLength={200} value={query} onChange={e => setQuery(e.target.value)} /></label>
        <label>Varyant durumu<select value={state} onChange={e => setState(e.target.value)}><option value="ALL">Tümü</option><option value="ACTIVE">Aktif</option><option value="INACTIVE">Pasif</option></select></label>
        <button className="primary-action" type="submit">Varyantları ara</button>
      </form>
      {dirty && <p className="admin-note">Başka varyant seçmek için mevcut düzenlemeyi kaydedin veya bırakın.</p>}
      {loading ? <p role="status">Varyantlar yükleniyor…</p> : listError ? <div role="alert"><p>{listError}</p><button className="table-action" onClick={() => setRevision(value => value + 1)}>Varyantları tekrar yükle</button></div> : <>
        <div className="variant-list">{data?.items.map(variant => <article key={variant.id}>
          <div><strong>{variant.skuCode}</strong><p>{variant.options || variant.variantKey}</p><small>Barkod: {variant.barcode ?? "Yok"}</small></div>
          <div><span className="source-badge">{variant.sourceKind === "ERP" ? "NETSIS" : "MANUEL"}</span><p>{variant.active ? "Aktif" : "Pasif"} · {money(variant.publicPrice)}</p><small>Stok: {variant.stockQuantity} · Birim: {unitLabel(variant.saleUnit, variant.packageQuantity)}</small></div>
          <button className="table-action" disabled={busy || dirty} onClick={() => choose(variant)} aria-label={`${variant.skuCode} varyantını aç`}>İncele / düzenle</button>
        </article>)}</div>
        {data?.items.length === 0 && <p>Filtreye uygun varyant bulunamadı.</p>}
        <nav className="ops-pagination" aria-label="Varyant sayfaları">
          <button disabled={page === 0} onClick={() => setPage(value => value - 1)}>Önceki varyant sayfası</button>
          <span>{data?.total ?? 0} varyant · Sayfa {page + 1} / {Math.max(1, Math.ceil((data?.total ?? 0) / 25))}</span>
          <button disabled={(page + 1) * 25 >= (data?.total ?? 0)} onClick={() => setPage(value => value + 1)}>Sonraki varyant sayfası</button>
        </nav>
      </>}
    </section>
  </div>;
}
