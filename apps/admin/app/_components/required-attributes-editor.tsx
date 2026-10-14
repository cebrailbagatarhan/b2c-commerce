"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { adminGet, adminRequest, type AdminCategory } from "../../lib/admin-client";
import type { CategoryRequirement, RequiredAttribute } from "../../lib/catalog-ops";
import "../catalog-ops.css";
import { useStaff } from "./admin-shell";

/** Marks category attributes as required. A rule only produces the "Zorunlu özellik eksik" warning. */
export function RequiredAttributesEditor() {
  const staff = useStaff();
  const canEdit = staff.roles.includes("ADMIN") || staff.roles.includes("MANAGEMENT");
  const [attributes, setAttributes] = useState<RequiredAttribute[]>([]);
  const [categories, setCategories] = useState<AdminCategory[]>([]);
  const [rules, setRules] = useState<CategoryRequirement[]>([]);
  const [loadError, setLoadError] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const [chosen, setChosen] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: "status" | "alert"; text: string } | null>(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    void Promise.all([
      adminGet<RequiredAttribute[]>("catalog/attributes", controller.signal),
      adminGet<AdminCategory[]>("catalog/categories", controller.signal),
      adminGet<CategoryRequirement[]>("catalog/required-attributes", controller.signal),
    ]).then(([attributeRows, categoryRows, ruleRows]) => {
      if (controller.signal.aborted) return;
      setAttributes(Array.isArray(attributeRows) ? attributeRows : []); setCategories(Array.isArray(categoryRows) ? categoryRows : []); setRules(Array.isArray(ruleRows) ? ruleRows : []); setLoadError("");
    }).catch(error => { if (!controller.signal.aborted) setLoadError(error instanceof Error ? error.message : "Zorunlu özellikler yüklenemedi."); });
    return () => controller.abort();
  }, [revision]);

  function choose(value: string) {
    setCategoryId(value); setMessage(null);
    setChosen(rules.find(rule => String(rule.categoryId) === value)?.attributes.map(attribute => attribute.id) ?? []);
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy || !categoryId) return;
    setBusy(true); setMessage(null);
    try {
      await adminRequest<CategoryRequirement>(`catalog/categories/${categoryId}/required-attributes`, "PUT", { attributeIds: chosen });
      setMessage({ kind: "status", text: "Zorunlu özellikler kaydedildi. Katalog sağlığı sayıları yenilenince güncellenir." });
      setRevision(value => value + 1);
    } catch (error) {
      setMessage({ kind: "alert", text: error instanceof Error ? error.message : "Kaydedilemedi." });
    } finally { setBusy(false); }
  }

  return <section className="admin-section" id="required-attributes" aria-labelledby="required-attributes-heading">
    <div className="admin-section-heading"><div><span>Veri kalitesi</span><h2 id="required-attributes-heading">Zorunlu kategori özellikleri</h2></div></div>
    <p className="admin-note">Bir kategoride zorunlu işaretlenen özellik, o kategorideki ve alt kategorilerindeki ürünlerde (ürün özelliği ya da varyant seçeneği olarak) girilmemişse ürün <Link href="/urunler?quality=MISSING_REQUIRED_ATTRIBUTE" prefetch={false}>“Zorunlu özellik eksik”</Link> kontrolünde listelenir. Bu yalnız uyarıdır; kaydetmeyi, yayını veya Netsis senkronunu engellemez.</p>
    {loadError && <p role="status">Zorunlu özellikler yüklenemedi: {loadError}</p>}
    <div className="table-wrap" tabIndex={0}>
      <table>
        <thead><tr><th>Kategori</th><th>Zorunlu özellikler</th></tr></thead>
        <tbody>
          {rules.map(rule => <tr key={rule.categoryId}><td>{rule.categoryName}</td><td>{rule.attributes.map(attribute => attribute.name).join(", ")}</td></tr>)}
          {!loadError && rules.length === 0 && <tr><td colSpan={2}>Henüz zorunlu özellik tanımlı değil.</td></tr>}
        </tbody>
      </table>
    </div>
    {canEdit ? <form className="admin-form" onSubmit={save} aria-label="Zorunlu özellikleri düzenle">
      <label><span>Kategori</span>
        <select value={categoryId} onChange={event => choose(event.target.value)} required>
          <option value="">Kategori seçin</option>
          {categories.map(category => <option key={category.id} value={category.id}>{category.name}</option>)}
        </select>
      </label>
      <fieldset className="required-attributes__choices" disabled={!categoryId || busy}>
        <legend>Bu kategoride zorunlu olacak özellikler</legend>
        {attributes.map(attribute => <label key={attribute.id}>
          <input type="checkbox" checked={chosen.includes(attribute.id)} onChange={event => setChosen(event.target.checked ? [...chosen, attribute.id] : chosen.filter(id => id !== attribute.id))} />
          <span>{attribute.name}</span>
        </label>)}
        {attributes.length === 0 && <small>Katalogda tanımlı özellik yok.</small>}
      </fieldset>
      <button type="submit" className="primary-action" disabled={busy || !categoryId}>{busy ? "Kaydediliyor…" : "Zorunlu özellikleri kaydet"}</button>
    </form> : <p className="admin-note">Zorunlu özellikleri yalnız yönetici ve yönetim rolleri değiştirebilir.</p>}
    {message && <p role={message.kind}>{message.text}</p>}
  </section>;
}
