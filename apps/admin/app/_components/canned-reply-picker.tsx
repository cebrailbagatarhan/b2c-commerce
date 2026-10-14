"use client";

import { useState } from "react";
import { adminGet, adminMutation } from "../../lib/admin-client";
import type { CannedReply, RenderedReply } from "../../lib/support";

/**
 * Loads the active reply templates on demand and inserts the server-rendered text into the
 * caller's (still editable) composer. Nothing is saved or sent from here.
 */
export function CannedReplyPicker({ accountId, orderKey, onInsert, label = "Hazır yanıt" }: {
  label?: string;
  accountId?: string | number;
  orderKey?: string;
  onInsert: (text: string) => void;
}) {
  const [replies, setReplies] = useState<CannedReply[] | null>(null);
  const [selected, setSelected] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  async function load() {
    setBusy(true);
    setMessage("");
    try {
      const list = await adminGet<CannedReply[]>("support/canned-replies");
      setReplies(list.filter((reply) => reply.active));
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Hazır yanıtlar yüklenemedi.");
    } finally { setBusy(false); }
  }

  async function insert() {
    if (!selected) return;
    setBusy(true);
    setMessage("");
    try {
      const rendered = await adminMutation<RenderedReply>(`support/canned-replies/${selected}/render`, {
        accountId: accountId === undefined ? null : Number(accountId),
        orderKey: orderKey ?? null,
      });
      onInsert(rendered.text);
      if (rendered.unresolved.length > 0) {
        setMessage(`Doldurulamayan alanlar metinde bırakıldı: ${rendered.unresolved.join(", ")}`);
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Hazır yanıt eklenemedi.");
    } finally { setBusy(false); }
  }

  if (!replies) {
    return (
      <div className="canned-picker">
        <button type="button" className="table-action" aria-label={`${label} seç`} disabled={busy} onClick={() => void load()}>Hazır yanıt seç</button>
        {message && <small role="alert">{message}</small>}
      </div>
    );
  }
  return (
    <div className="canned-picker">
      <label>{label} şablonu
        <select value={selected} onChange={(event) => setSelected(event.target.value)}>
          <option value="">Seçin…</option>
          {replies.map((reply) => <option key={reply.id} value={reply.id}>{reply.category} · {reply.title}</option>)}
        </select>
      </label>
      <button type="button" className="table-action" aria-label={`${label} metne ekle`} disabled={busy || !selected} onClick={() => void insert()}>Metne ekle</button>
      {replies.length === 0 && <small>Etkin hazır yanıt yok.</small>}
      {message && <small role="status">{message}</small>}
    </div>
  );
}
