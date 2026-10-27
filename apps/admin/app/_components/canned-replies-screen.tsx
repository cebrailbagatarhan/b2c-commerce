"use client";

import { useState, type FormEvent } from "react";
import { adminMutation, adminRequest } from "../../lib/admin-client";
import { cannedPlaceholders, type CannedReply } from "../../lib/support";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

type Draft = { id: number | null; version: number; title: string; category: string; body: string; active: boolean };
const empty: Draft = { id: null, version: 0, title: "", category: "", body: "", active: true };

export function CannedRepliesScreen() {
  const { data, reload, ...state } = useAdminData<CannedReply[]>("support/canned-replies");
  const [draft, setDraft] = useState<Draft>(empty);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    setMessage("");
    const body = { title: draft.title, category: draft.category, body: draft.body, active: draft.active, version: draft.version };
    try {
      if (draft.id === null) await adminMutation<CannedReply>("support/canned-replies", body);
      else await adminRequest<CannedReply>(`support/canned-replies/${draft.id}`, "PUT", body);
      setDraft(empty);
      setMessage("Hazır yanıt kaydedildi.");
      reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Hazır yanıt kaydedilemedi.");
    } finally { setBusy(false); }
  }

  async function remove(reply: CannedReply) {
    if (busy) return;
    setBusy(true);
    setMessage("");
    try {
      await adminRequest<void>(`support/canned-replies/${reply.id}`, "DELETE");
      if (draft.id === reply.id) setDraft(empty);
      reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Hazır yanıt silinemedi.");
    } finally { setBusy(false); }
  }

  if (!data) return <AdminLoadState {...state} reload={reload} />;
  return (
    <section className="admin-section">
      <div className="admin-section-heading">
        <div><span>Destek</span><h1>Hazır yanıtlar</h1></div>
        <small>{data.length} şablon</small>
      </div>
      {message && <div className="admin-alert" role="status">{message}</div>}
      <form className="admin-form" onSubmit={save}>
        <div className="admin-form__heading">
          <div>
            <strong>{draft.id === null ? "Yeni hazır yanıt" : "Hazır yanıtı düzenle"}</strong>
            <small>Kullanılabilir alanlar: {cannedPlaceholders.map((name) => `{{${name}}}`).join(", ")}. Bilinmeyen alanlar olduğu gibi kalır.</small>
          </div>
        </div>
        <label>Başlık<input value={draft.title} maxLength={120} required onChange={(e) => setDraft({ ...draft, title: e.target.value })} /></label>
        <label>Kategori<input value={draft.category} maxLength={40} required onChange={(e) => setDraft({ ...draft, category: e.target.value })} /></label>
        <label>Metin<textarea value={draft.body} maxLength={2000} rows={6} required onChange={(e) => setDraft({ ...draft, body: e.target.value })} /></label>
        <label><input type="checkbox" checked={draft.active} onChange={(e) => setDraft({ ...draft, active: e.target.checked })} /> Etkin (destek ekibi kullanabilir)</label>
        <div>
          <button className="primary-action" type="submit" disabled={busy}>{draft.id === null ? "Hazır yanıt ekle" : "Değişiklikleri kaydet"}</button>
          {draft.id !== null && <button type="button" className="table-action" onClick={() => setDraft(empty)}>Vazgeç</button>}
        </div>
      </form>
      <div className="table-wrap" tabIndex={0}>
        <table>
          <thead><tr><th>Başlık</th><th>Kategori</th><th>Durum</th><th>Güncelleme</th><th></th></tr></thead>
          <tbody>
            {data.map((reply) => (
              <tr key={reply.id}>
                <td>{reply.title}</td>
                <td>{reply.category}</td>
                <td>{reply.active ? "Etkin" : "Pasif"}</td>
                <td>{date(reply.updatedAt)}</td>
                <td>
                  <button type="button" className="table-action" aria-label={`${reply.title} düzenle`} onClick={() => setDraft({ id: reply.id, version: reply.version, title: reply.title, category: reply.category, body: reply.body, active: reply.active })}>Düzenle</button>
                  <button type="button" className="table-action" aria-label={`${reply.title} sil`} disabled={busy} onClick={() => void remove(reply)}>Sil</button>
                </td>
              </tr>
            ))}
            {data.length === 0 && <tr><td colSpan={5}>Hazır yanıt yok.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
