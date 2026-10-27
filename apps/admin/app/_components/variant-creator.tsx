"use client";

import { useState, type FormEvent } from "react";
import { adminGet, adminRequest } from "../../lib/admin-client";
import { isPackagedUnit, saleUnits, type SaleUnit, type Variant } from "../../lib/variants";

type Option = { id: number; attributeId: number; attributeCode: string; attributeName: string; optionCode: string; optionLabel: string };
const empty = { skuCode: "", barcode: "", publicPrice: "", stockQuantity: "0", vatRate: "20", active: false, saleUnit: "ADET" as SaleUnit, packageQuantity: "1" };
const blankOption = { attributeCode: "", attributeName: "", optionCode: "", optionLabel: "" };
export function VariantCreator({ productId, disabled, onCreated }: { productId: string; disabled: boolean; onCreated: (variant: Variant) => void }) {
  const [open, setOpen] = useState(false), [busy, setBusy] = useState(false);
  const [query, setQuery] = useState(""), [options, setOptions] = useState<Option[]>([]), [chosen, setChosen] = useState<Option[]>([]);
  const [form, setForm] = useState(empty), [optionForm, setOptionForm] = useState(blankOption);
  const [error, setError] = useState(""), [message, setMessage] = useState("");
  const path = `catalog/products/${productId}/variants`;
  async function findOptions() {
    setBusy(true); setError("");
    try { setOptions(await adminGet<Option[]>(`${path}/options?q=${encodeURIComponent(query)}`)); }
    catch (e) { setError(e instanceof Error ? e.message : "Seçenekler yüklenemedi."); }
    finally { setBusy(false); }
  }
  function choose(option: Option) {
    setChosen(current => [...current.filter(o => o.attributeId !== option.attributeId), option]);
  }
  async function defineOption(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(""); setMessage("");
    try {
      const option = await adminRequest<Option>(`${path}/options`, "POST", optionForm);
      choose(option); setOptionForm(blankOption); setMessage("Seçenek tanımlandı ve kombinasyona eklendi.");
    } catch (e) { setError(e instanceof Error ? e.message : "Seçenek tanımlanamadı."); }
    finally { setBusy(false); }
  }
  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(""); setMessage("");
    try {
      const variant = await adminRequest<Variant>(path, "POST", { ...form, optionIds: chosen.map(o => o.id),
        publicPrice: form.publicPrice === "" ? null : Number(form.publicPrice), stockQuantity: Number(form.stockQuantity), vatRate: Number(form.vatRate),
        packageQuantity: isPackagedUnit(form.saleUnit) ? Number(form.packageQuantity) : 1 });
      setForm(empty); setChosen([]); setOpen(false); setMessage("Yeni varyant oluşturuldu."); onCreated(variant);
    } catch (e) { setError(e instanceof Error ? e.message : "Varyant oluşturulamadı."); }
    finally { setBusy(false); }
  }
  return <section className="admin-section variant-creator" aria-label="Yeni varyant oluşturma">
    <button className="table-action" disabled={disabled || busy} onClick={() => { setOpen(!open); setError(""); }}>{open ? "Yeni varyant formunu gizle" : "Yeni varyant oluştur"}</button>
    {message && <p role="status">{message}</p>}
    {open && <>
      <h2>Seçenek kombinasyonu</h2>
      <p>Her özellikten bir seçenek seçin. Satış birimi ve paket adedini aşağıda siz belirlersiniz; hiçbir dönüşüm tahmin edilmez. Yeni kayıt varsayılan olarak pasiftir.</p>
      {error && <p role="alert">{error}</p>}
      <form className="ops-filters" onSubmit={event => { event.preventDefault(); void findOptions(); }}>
        <label>Özellik veya seçenek ara<input maxLength={100} value={query} onChange={e => setQuery(e.target.value)} /></label>
        <button type="submit" className="table-action" disabled={busy}>Seçenekleri bul</button>
      </form>
      <p>İlk 200 eşleşme gösterilir; daha fazla sonuç için aramayı daraltın.</p>
      <div className="variant-option-list">{options.map(option => <button key={option.id} type="button" className="table-action"
        disabled={busy || (chosen.length >= 6 && !chosen.some(o => o.attributeId === option.attributeId))}
        onClick={() => choose(option)}>{option.attributeName}: {option.optionLabel}</button>)}</div>
      <ul aria-label="Seçilen kombinasyon">{chosen.map(option => <li key={option.id}>{option.attributeName}: {option.optionLabel} <button type="button" disabled={busy} onClick={() => setChosen(current => current.filter(o => o.id !== option.id))}>Kaldır · {option.optionLabel}</button></li>)}</ul>
      <details><summary>Yeni özellik / seçenek tanımla</summary>
        <form onSubmit={defineOption} className="admin-form"><fieldset disabled={busy || chosen.length >= 6}>
          <div className="form-grid">
            <label>Özellik adı<input required maxLength={180} placeholder="Renk" value={optionForm.attributeName} onChange={e => setOptionForm({ ...optionForm, attributeName: e.target.value })} /></label>
            <label>Özellik kodu<input required maxLength={96} pattern="[a-z0-9][a-z0-9-]*" placeholder="renk" value={optionForm.attributeCode} onChange={e => setOptionForm({ ...optionForm, attributeCode: e.target.value })} /></label>
            <label>Seçenek adı<input required maxLength={180} placeholder="Mavi" value={optionForm.optionLabel} onChange={e => setOptionForm({ ...optionForm, optionLabel: e.target.value })} /></label>
            <label>Seçenek kodu<input required maxLength={96} pattern="[a-z0-9][a-z0-9-]*" placeholder="mavi" value={optionForm.optionCode} onChange={e => setOptionForm({ ...optionForm, optionCode: e.target.value })} /></label>
          </div><p>Kodlar küçük harf, rakam ve tire içerir. Mevcut tanımlar değiştirilmez; aynı kod farklı adla kullanılamaz.</p>
          <button className="table-action" type="submit">Seçeneği tanımla</button>
        </fieldset></form>
      </details>
      <form onSubmit={create} className="admin-form"><fieldset disabled={busy || disabled}>
        <div className="form-grid">
          <label>Yeni varyant SKU<input required maxLength={96} value={form.skuCode} onChange={e => setForm({ ...form, skuCode: e.target.value })} /></label>
          <label>Yeni varyant barkodu<input maxLength={96} value={form.barcode} onChange={e => setForm({ ...form, barcode: e.target.value })} /></label>
          <label>Yeni varyant fiyatı<input type="number" min="0" max="999999999999.99" step="0.01" value={form.publicPrice} onChange={e => setForm({ ...form, publicPrice: e.target.value })} /></label>
          <label>Yeni varyant stok miktarı<input required type="number" min="0" max="99999999999.999" step="0.001" value={form.stockQuantity} onChange={e => setForm({ ...form, stockQuantity: e.target.value })} /></label>
          <label>Yeni varyant KDV<input required type="number" min="0" max="100" step="0.01" value={form.vatRate} onChange={e => setForm({ ...form, vatRate: e.target.value })} /></label>
          <label>Yeni varyant satış birimi<select value={form.saleUnit} onChange={e => setForm({ ...form, saleUnit: e.target.value as SaleUnit, packageQuantity: isPackagedUnit(e.target.value) ? form.packageQuantity : "1" })}>
            {saleUnits.map(unit => <option key={unit.value} value={unit.value}>{unit.label}</option>)}</select></label>
          <label>Yeni varyant paket adedi<input required type="number" min="0.001" max="99999999999.999" step="0.001" disabled={!isPackagedUnit(form.saleUnit)} value={form.packageQuantity} onChange={e => setForm({ ...form, packageQuantity: e.target.value })} /></label>
          <label className="check-row"><input type="checkbox" checked={form.active} onChange={e => setForm({ ...form, active: e.target.checked })} /> Yeni varyant aktif</label>
        </div>
        <p className="admin-note">Paket adedi yalnız kutu, paket ve koli için girilir (kutu + 12 = 12&apos;li kutu). Aynı barkod farklı birim veya paket adedine bağlanamaz.</p>
        <button className="primary-action" type="submit" disabled={chosen.length === 0 || chosen.length > 6}>Varyantı oluştur</button>
      </fieldset></form>
    </>}
  </section>;
}
