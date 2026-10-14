"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { adminMutation, adminRequest } from "../../lib/admin-client";
import { timelineGroups, type QueuedMessage, type SupportNote, type TimelinePage } from "../../lib/support";
import { AdminLoadState, useAdminData } from "./admin-data";
import { useStaff } from "./admin-shell";
import { date } from "./admin-format";
import { CannedReplyPicker } from "./canned-reply-picker";

export function MemberTimeline({ accountId }: { accountId: string }) {
  const [page, setPage] = useState(0);
  const timeline = useAdminData<TimelinePage>(`members/${accountId}/timeline?page=${page}&size=25`);
  const notes = useAdminData<SupportNote[]>(`members/${accountId}/support-notes`);
  const staff = useStaff();
  const isAdmin = staff.roles.includes("ADMIN");

  const [note, setNote] = useState("");
  const [noteKey, setNoteKey] = useState("");
  const [editing, setEditing] = useState<{ id: number; body: string } | null>(null);
  const [message, setMessage] = useState("");
  const [mail, setMail] = useState("");
  const [mailKey, setMailKey] = useState("");
  const [mailStatus, setMailStatus] = useState("");
  const [busy, setBusy] = useState(false);

  async function run(action: () => Promise<void>) {
    if (busy) return;
    setBusy(true);
    setMessage("");
    try { await action(); }
    catch (error) { setMessage(error instanceof Error ? error.message : "İşlem başarısız."); }
    finally { setBusy(false); }
  }

  function addNote(event: FormEvent) {
    event.preventDefault();
    const key = noteKey || crypto.randomUUID();
    setNoteKey(key);
    void run(async () => {
      await adminMutation(`members/${accountId}/support-notes`, { requestKey: key, body: note });
      setNote(""); setNoteKey("");
      notes.reload(); timeline.reload();
    });
  }

  function saveEdit(event: FormEvent) {
    event.preventDefault();
    if (!editing) return;
    void run(async () => {
      await adminRequest(`support-notes/${editing.id}`, "PATCH", { body: editing.body });
      setEditing(null);
      notes.reload();
    });
  }

  function removeNote(id: number) {
    void run(async () => {
      await adminRequest(`support-notes/${id}`, "DELETE");
      notes.reload(); timeline.reload();
    });
  }

  function queueMail(event: FormEvent) {
    event.preventDefault();
    const key = mailKey || crypto.randomUUID();
    setMailKey(key);
    setMailStatus("");
    void run(async () => {
      const queued = await adminMutation<QueuedMessage>(`members/${accountId}/support-messages`, { requestKey: key, body: mail });
      setMailStatus(queued.duplicate
        ? "Bu mesaj zaten kuyruğa alınmıştı; yeniden eklenmedi."
        : "Mesaj e-posta kuyruğuna alındı. Teslim edildiği anlamına gelmez; durumu Bildirimler ekranından izleyin.");
      setMail(""); setMailKey("");
      timeline.reload();
    });
  }

  if (!timeline.data) return <AdminLoadState {...timeline} />;
  const data = timeline.data;
  const pages = Math.max(1, Math.ceil(data.total / data.size));

  return (
    <div className="ops-stack member-timeline">
      {message && <p role="alert" className="admin-alert">{message}</p>}
      <section>
        <h2>Zaman çizelgesi</h2>
        <ol className="ops-timeline">
          {data.items.map((item, index) => (
            <li key={`${item.type}-${item.time}-${index}`}>
              <p>{item.link ? <Link href={item.link}>{item.summary}</Link> : item.summary}</p>
              <small>{timelineGroups[item.group] ?? item.group} · {date(item.time)}</small>
            </li>
          ))}
        </ol>
        {data.items.length === 0 && <p>Kayıt yok.</p>}
        <div className="ops-pagination">
          <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Yeni kayıtlar</button>
          <span>Sayfa {page + 1} / {pages}</span>
          <button type="button" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Eski kayıtlar</button>
        </div>
      </section>

      <section>
        <h2>Destek notları</h2>
        <p className="admin-note">Notlar yalnız personele görünür; müşteriye gösterilmez ve veri dökümüne girmez. Yazan kişi 15 dakika içinde düzenleyebilir.</p>
        <form className="ops-form" onSubmit={addNote}>
          <label>Destek notu
            <textarea value={note} maxLength={2000} required disabled={busy} onChange={(e) => { setNote(e.target.value); setNoteKey(""); }} />
          </label>
          <CannedReplyPicker label="Not için hazır yanıt" accountId={accountId} onInsert={(text) => { setNote(text); setNoteKey(""); }} />
          <button className="primary-action" disabled={busy || !note.trim()}>Not ekle</button>
        </form>
        <ol className="ops-timeline">
          {(notes.data ?? []).map((item) => (
            <li key={item.id}>
              {editing?.id === item.id ? (
                <form className="ops-form" onSubmit={saveEdit}>
                  <label>Notu düzenle
                    <textarea value={editing.body} maxLength={2000} required onChange={(e) => setEditing({ id: item.id, body: e.target.value })} />
                  </label>
                  <button className="primary-action" disabled={busy || !editing.body.trim()}>Kaydet</button>
                  <button type="button" className="table-action" onClick={() => setEditing(null)}>Vazgeç</button>
                </form>
              ) : (
                <>
                  <p className="ops-text">{item.body}</p>
                  <small>
                    {item.authorName ?? "Eski personel"} · {date(item.createdAt)}{item.editedAt ? " · düzenlendi" : ""}
                    {item.orderKey ? ` · sipariş ${item.orderKey}` : ""}
                  </small>
                  {item.editable && <button type="button" className="table-action" onClick={() => setEditing({ id: item.id, body: item.body })}>Düzenle</button>}
                  {isAdmin && <button type="button" className="table-action" disabled={busy} onClick={() => removeNote(item.id)}>Sil</button>}
                </>
              )}
            </li>
          ))}
        </ol>
        {notes.data && notes.data.length === 0 && <p>Destek notu yok.</p>}
      </section>

      <section>
        <h2>Müşteriye e-posta</h2>
        <p className="admin-note">Mesaj bildirim kuyruğuna alınır; gerçek gönderim e-posta sağlayıcısı ve bildirim işçisine bağlıdır, teslim edildiği garanti edilmez.</p>
        <form className="ops-form" onSubmit={queueMail}>
          <label>Müşteriye gidecek mesaj
            <textarea value={mail} maxLength={2000} required disabled={busy} onChange={(e) => { setMail(e.target.value); setMailKey(""); }} />
          </label>
          <CannedReplyPicker label="E-posta için hazır yanıt" accountId={accountId} onInsert={(text) => { setMail(text); setMailKey(""); }} />
          <button className="primary-action" disabled={busy || !mail.trim()}>E-posta olarak kuyruğa al</button>
        </form>
        {mailStatus && <p role="status">{mailStatus}</p>}
      </section>
    </div>
  );
}
