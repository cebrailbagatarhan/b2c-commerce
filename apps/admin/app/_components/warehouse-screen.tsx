"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { taskStatus, type FulfilmentQueue, type PickListCreated, type PickListRow } from "../../lib/fulfilment";
import "../fulfilment.css";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

export function WarehouseScreen() {
  const router = useRouter();
  const [filters, setFilters] = useState({ status: "", assignee: "", q: "" });
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const params = new URLSearchParams({ status: filters.status, assignee: filters.assignee, q: filters.q, page: String(page) });
  const { data, ...state } = useAdminData<FulfilmentQueue>(`fulfilment/queue?${params.toString()}`);
  const lists = useAdminData<PickListRow[]>("fulfilment/pick-lists");

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setPage(0);
    setSelected(new Set());
    setFilters({ status: String(form.get("status") ?? ""), assignee: String(form.get("assignee") ?? ""), q: String(form.get("q") ?? "").trim() });
  }
  function toggle(key: string) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(key)) next.delete(key); else if (next.size < 100) next.add(key);
      return next;
    });
  }
  async function createList() {
    if (busy || selected.size === 0) return;
    setBusy(true);
    setError("");
    try {
      const created = await adminMutation<PickListCreated>("fulfilment/pick-lists", { orderKeys: [...selected] });
      router.push(`/depo/toplama-listesi/${encodeURIComponent(created.listKey)}`);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Toplama listesi oluşturulamadı.");
      setBusy(false);
    }
  }

  return (
    <div className="wh-stack">
      <section className="admin-section">
        <div className="admin-section-heading">
          <div><span>Depo operasyonu</span><h1>Depo toplama kuyruğu</h1></div>
          <small>{data?.total ?? "…"} sipariş</small>
        </div>
        <p className="admin-note">Ödenmiş ve henüz sevk edilmemiş siparişler en eskiden yeniye sıralanır. Bu ekran stok miktarını değiştirmez.</p>
        <form className="ops-filters" onSubmit={applyFilters}>
          <label>Toplama durumu
            <select name="status" defaultValue="">
              <option value="">Tümü</option>
              {Object.entries(taskStatus).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          <label>Sorumlu
            <select name="assignee" defaultValue="">
              <option value="">Herkes</option>
              <option value="ME">Bende olanlar</option>
              <option value="UNASSIGNED">Sorumlusu olmayanlar</option>
            </select>
          </label>
          <label>Sipariş no<input name="q" type="search" maxLength={120} /></label>
          <button className="primary-action" type="submit">Kuyruğu filtrele</button>
        </form>
        {error && <p className="admin-alert" role="alert">{error}</p>}
        <div className="wh-toolbar">
          <button className="primary-action" type="button" disabled={busy || selected.size === 0} onClick={() => void createList()}>
            Seçilenlerden toplama listesi oluştur ({selected.size})
          </button>
          {selected.size > 0 && <button className="table-action" type="button" onClick={() => setSelected(new Set())}>Seçimi temizle</button>}
        </div>
        {!data ? <AdminLoadState {...state} /> : (
          <>
            <div className="table-wrap" tabIndex={0}>
              <table>
                <thead><tr><th>Seç</th><th>Sipariş</th><th>Durum</th><th>Sorumlu</th><th>İlerleme</th><th>Ödeme zamanı</th><th>İşlem</th></tr></thead>
                <tbody>
                  {data.items.map((row) => (
                    <tr key={row.orderKey}>
                      <td>
                        <label className="wh-row-label">
                          <input className="wh-check" type="checkbox" checked={selected.has(row.orderKey)} onChange={() => toggle(row.orderKey)} aria-label={`${row.orderKey} siparişini listeye ekle`} />
                        </label>
                      </td>
                      <td>{row.orderKey}</td>
                      <td><span className="wh-badge">{taskStatus[row.taskStatus] ?? row.taskStatus}</span></td>
                      <td>{row.assigneeEmail ?? "—"}</td>
                      <td>{row.pickedUnits}/{row.unitCount} adet · {row.lineCount} satır</td>
                      <td>{date(row.paidAt)}</td>
                      <td><Link className="table-action" href={`/depo/${encodeURIComponent(row.orderKey)}`}>Aç</Link></td>
                    </tr>
                  ))}
                  {!data.items.length && <tr><td colSpan={7}>Kuyrukta toplanacak sipariş yok.</td></tr>}
                </tbody>
              </table>
            </div>
            <div className="ops-pagination">
              <button disabled={page === 0} onClick={() => { setPage((p) => p - 1); setSelected(new Set()); }}>Önceki</button>
              <span>Sayfa {page + 1} · {data.total} kayıt</span>
              <button disabled={(page + 1) * data.size >= data.total} onClick={() => { setPage((p) => p + 1); setSelected(new Set()); }}>Sonraki</button>
            </div>
          </>
        )}
      </section>
      <section className="admin-section">
        <h2>Son toplama listeleri</h2>
        {lists.data ? (
          <ul>
            {lists.data.map((list) => (
              <li key={list.listKey}>
                <Link href={`/depo/toplama-listesi/${encodeURIComponent(list.listKey)}`}>{date(list.createdAt)}</Link> · {list.orderCount} sipariş · {list.createdByEmail ?? "Eski personel"}
              </li>
            ))}
            {!lists.data.length && <li>Henüz toplama listesi yok.</li>}
          </ul>
        ) : <p role="status">{lists.error || "Listeler yükleniyor…"}</p>}
      </section>
    </div>
  );
}
