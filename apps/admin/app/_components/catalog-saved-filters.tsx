"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import { adminGet, adminMutation, adminRequest } from "../../lib/admin-client";
import { sameFilters, toCatalogFilters, type CatalogFilters, type SavedFilter } from "../../lib/catalog-ops";
import "../catalog-ops.css";
import { useStaff } from "./admin-shell";

type Props = {
  /** The filters currently applied to the list; "save" stores exactly these. */
  current: CatalogFilters;
  onApply: (filters: CatalogFilters) => void;
};

/** Named filter sets: personal for every catalog role, shareable with everyone by ADMIN. */
export function CatalogSavedFilters({ current, onApply }: Props) {
  const staff = useStaff();
  const isAdmin = staff.roles.includes("ADMIN");
  const [filters, setFilters] = useState<SavedFilter[]>([]);
  const [selectedId, setSelectedId] = useState("");
  const [loadError, setLoadError] = useState("");
  const [naming, setNaming] = useState(false);
  const [name, setName] = useState("");
  const [shared, setShared] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: "status" | "alert"; text: string } | null>(null);

  const load = useCallback(async (signal?: AbortSignal) => {
    try {
      const rows = await adminGet<SavedFilter[]>("catalog/saved-filters", signal);
      if (!signal?.aborted) { setFilters(Array.isArray(rows) ? rows : []); setLoadError(""); }
    } catch (error) {
      if (!signal?.aborted) setLoadError(error instanceof Error ? error.message : "Kayıtlı filtreler yüklenemedi.");
    }
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load]);

  const selected = filters.find(filter => String(filter.id) === selectedId) ?? null;

  async function run(action: () => Promise<string | void>) {
    if (busy) return;
    setBusy(true); setMessage(null);
    try {
      const done = await action();
      if (done) setMessage({ kind: "status", text: done });
      await load();
    } catch (error) {
      setMessage({ kind: "alert", text: error instanceof Error ? error.message : "İşlem tamamlanamadı." });
    } finally { setBusy(false); }
  }

  function save(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      const created = await adminMutation<SavedFilter>("catalog/saved-filters", { name, shared, filters: current });
      setSelectedId(String(created.id)); setNaming(false); setName(""); setShared(false);
      return `“${created.name}” filtresi kaydedildi.`;
    });
  }

  return <section className="catalog-saved" aria-label="Kayıtlı filtreler">
    <strong>Kayıtlı filtreler</strong>
    <div className="catalog-saved__row">
      <label><span>Kayıtlı filtre</span>
        <select value={selectedId} onChange={event => { setSelectedId(event.target.value); setMessage(null); }}>
          <option value="">{filters.length === 0 ? "Kayıtlı filtre yok" : "Bir filtre seçin"}</option>
          {filters.map(filter => <option key={filter.id} value={filter.id}>{filter.name}{filter.shared ? (filter.mine ? " · herkesle paylaşılıyor" : ` · paylaşılan (${filter.ownerLabel ?? "yönetici"})`) : ""}</option>)}
        </select>
      </label>
      <button type="button" className="table-action" disabled={!selected || busy} onClick={() => { if (selected) { onApply(toCatalogFilters(selected.filters)); setMessage({ kind: "status", text: `“${selected.name}” uygulandı.` }); } }}>Filtreyi uygula</button>
      <button type="button" className="table-action" disabled={!selected?.editable || busy || sameFilters(current, toCatalogFilters(selected.filters))}
        onClick={() => selected && void run(async () => {
          await adminRequest<SavedFilter>(`catalog/saved-filters/${selected.id}`, "PUT", { version: selected.version, filters: current });
          return `“${selected.name}” güncellendi.`;
        })}>Seçiliyi mevcut filtreyle güncelle</button>
      <button type="button" className="table-action" disabled={!selected?.editable || busy}
        onClick={() => selected && window.confirm(`“${selected.name}” filtresi silinsin mi?`) && void run(async () => {
          await adminRequest<void>(`catalog/saved-filters/${selected.id}`, "DELETE");
          setSelectedId("");
          return `“${selected.name}” silindi.`;
        })}>Sil</button>
      <button type="button" className="table-action" disabled={busy} onClick={() => { setNaming(value => !value); setMessage(null); }}>Mevcut filtreyi kaydet</button>
    </div>
    {naming && <form className="catalog-saved__row" onSubmit={save}>
      <label><span>Filtre adı</span><input type="text" required maxLength={80} value={name} onChange={event => setName(event.target.value)} placeholder="Örn. Yayında, barkodsuz" /></label>
      {isAdmin && <label className="catalog-saved__checkbox"><input type="checkbox" checked={shared} onChange={event => setShared(event.target.checked)} /><span>Tüm katalog personeliyle paylaş</span></label>}
      <button type="submit" className="primary-action" disabled={busy || !name.trim()}>Kaydet</button>
    </form>}
    {selected?.shared && !selected.editable && <small>Paylaşılan filtreyi yalnız yönetici (ADMIN) değiştirebilir veya silebilir.</small>}
    {loadError && <small role="status">Kayıtlı filtreler yüklenemedi: {loadError}</small>}
    {message && <p role={message.kind}>{message.text}</p>}
  </section>;
}
