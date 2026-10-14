"use client";

import { useState, type FormEvent } from "react";
import type { AuditPage } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

const TARGET_TYPES = ["STAFF_ACCOUNT", "CATALOG_PRODUCT", "CATALOG_SKU", "CATALOG_IMPORT", "CATALOG_OPTION", "ORDER", "RETURN", "NOTIFICATION", "STOREFRONT", "STOREFRONT_ASSET", "CAMPAIGN", "COUPON"];

export function AuditScreen() {
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const { data, ...state } = useAdminData<AuditPage>(`audit-events?${query}&page=${page}&size=50`);

  function filter(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const params = new URLSearchParams();
    for (const key of ["actor", "action", "targetType", "from", "to"]) {
      const value = String(form.get(key) || "");
      if (value) params.set(key, value);
    }
    setPage(0);
    setQuery(params.toString());
  }

  return (
    <section className="admin-section">
      <div className="admin-section-heading">
        <div><span>Güvenlik ve izlenebilirlik</span><h1>Denetim kaydı</h1></div>
        <small>{data?.total ?? "…"} kayıt · tarihler İstanbul saatine göre</small>
      </div>
      <form className="ops-filters" onSubmit={filter}>
        <label>İşlemi yapan (e-posta)<input name="actor" type="search" maxLength={120} /></label>
        <label>İşlem (ör. STAFF_, CATALOG_)<input name="action" type="search" maxLength={96} /></label>
        <label>Hedef türü<select name="targetType"><option value="">Tümü</option>{TARGET_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}</select></label>
        <label>Başlangıç tarihi<input name="from" type="date" /></label>
        <label>Bitiş tarihi<input name="to" type="date" /></label>
        <button className="primary-action" type="submit">Filtrele</button>
      </form>
      {!data ? <AdminLoadState {...state} /> : (
        <>
          <div className="table-wrap" tabIndex={0}>
            <table>
              <thead><tr><th>Zaman</th><th>İşlemi yapan</th><th>İşlem</th><th>Hedef</th><th>Ayrıntı</th></tr></thead>
              <tbody>
                {data.items.map((event) => (
                  <tr key={event.id}>
                    <td>{date(event.createdAt)}</td>
                    <td>{event.actorEmail ?? "Sistem / silinmiş hesap"}</td>
                    <td>{event.action}</td>
                    <td>{event.targetType ?? "—"}{event.targetKey ? ` · ${event.targetKey}` : ""}</td>
                    <td><code>{Object.keys(event.metadata ?? {}).length ? JSON.stringify(event.metadata) : "—"}</code></td>
                  </tr>
                ))}
                {data.items.length === 0 && <tr><td colSpan={5}>Bu filtrelerle kayıt bulunamadı.</td></tr>}
              </tbody>
            </table>
          </div>
          <div className="ops-pagination">
            <button disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Önceki</button>
            <span>Sayfa {page + 1} · {data.total} kayıt</span>
            <button disabled={(page + 1) * data.size >= data.total} onClick={() => setPage((p) => p + 1)}>Sonraki</button>
          </div>
        </>
      )}
    </section>
  );
}
