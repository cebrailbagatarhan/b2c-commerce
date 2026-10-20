"use client";

import { brand } from "@29harf/ui/brand";
import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

type Answer = { author: string; body: string; answeredAt: string; updatedAt: string | null };
type Question = {
  id: number; key: string; productId: number; productSlug: string; productName: string; question: string;
  askerDisplay: string; status: "PENDING" | "PUBLISHED" | "REJECTED" | "HIDDEN"; reason: string | null;
  createdAt: string; publishedAt: string | null; moderatedAt: string | null; answer: Answer | null;
};
type Queue = { items: Question[]; page: number; size: number; totalItems: number; counts: Record<string, number> };

const statusLabels: Record<string, string> = {
  PENDING: "Bekliyor", PUBLISHED: "Yayında", REJECTED: "Reddedildi", HIDDEN: "Gizli",
};

export function ProductQuestionsScreen() {
  const [status, setStatus] = useState("PENDING");
  const [product, setProduct] = useState("");
  const [productInput, setProductInput] = useState("");
  const [unanswered, setUnanswered] = useState(false);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<number | null>(null);
  const query = new URLSearchParams({ status, productSlug: product, unanswered: String(unanswered), page: String(page), size: "25" });
  const fresh = useAdminData<Queue>(`product-questions?${query}`);
  const { reload } = fresh;
  // Keep showing the last queue while a refresh is in flight so open panels and notices survive.
  const [data, setData] = useState<Queue | null>(null);
  const [notice, setNotice] = useState("");
  useEffect(() => { if (fresh.data) setData(fresh.data); }, [fresh.data]);
  const load = { loading: fresh.loading, error: fresh.error, reload };

  function applyProduct(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setProduct(productInput.trim());
    setPage(0);
    setSelected(null);
  }

  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>Mağaza içeriği</span><h1>Soru &amp; Cevap</h1></div></div>
    <p className="admin-note">Müşteri soruları siz yayımlayana kadar mağazada görünmez. Cevaplar mağazada her zaman “{brand.name}” adıyla yayımlanır; soranın kimliği bu ekranda gösterilmez.</p>
    <div className="admin-actions" role="group" aria-label="Soru durumu">
      {Object.entries(statusLabels).map(([value, text]) => <button
        key={value} type="button" className="table-action" aria-pressed={status === value}
        onClick={() => { setStatus(value); setPage(0); setSelected(null); }}
      >{text}{data ? ` (${data.counts[value] ?? 0})` : ""}</button>)}
      <button type="button" className="table-action" aria-pressed={status === ""} onClick={() => { setStatus(""); setPage(0); setSelected(null); }}>Tümü</button>
    </div>
    <form onSubmit={applyProduct} className="admin-actions">
      <label className="invoice-filter">Ürün kodu (slug)
        <input value={productInput} onChange={(event) => setProductInput(event.target.value)} placeholder="ornek-urun" />
      </label>
      <button type="submit" className="table-action">Ürüne göre süz</button>
      <label className="invoice-filter"><span>
        <input type="checkbox" checked={unanswered} onChange={(event) => { setUnanswered(event.target.checked); setPage(0); }} /> Yalnız cevapsızlar
      </span></label>
    </form>
    {notice && <p className="admin-note" role="status">{notice}</p>}
    {!data ? <AdminLoadState {...load} /> : <>
      <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Soru</th><th>Ürün</th><th>Soran</th><th>Durum</th><th>Tarih</th><th>İşlem</th></tr></thead><tbody>
        {data.items.map((row) => <tr key={row.id}>
          <td>{row.question.length > 140 ? `${row.question.slice(0, 140)}…` : row.question}{row.answer && <small>Cevaplandı</small>}</td>
          <td><Link href={`/urunler/${row.productId}`}>{row.productName}</Link><small>{row.productSlug}</small></td>
          <td>{row.askerDisplay}</td>
          <td>{statusLabels[row.status]}</td>
          <td>{date(row.createdAt)}</td>
          <td><button type="button" className="table-action" onClick={() => setSelected(selected === row.id ? null : row.id)}>{selected === row.id ? "Kapat" : "Aç"}</button></td>
        </tr>)}
        {data.items.length === 0 && <tr><td colSpan={6}>Bu süzgeçte soru yok.</td></tr>}
      </tbody></table></div>
      <div className="ops-pagination">
        <button type="button" disabled={page === 0} onClick={() => setPage((value) => value - 1)}>Önceki</button>
        <span>Sayfa {page + 1} · {data.totalItems} kayıt</span>
        <button type="button" disabled={(page + 1) * data.size >= data.totalItems} onClick={() => setPage((value) => value + 1)}>Sonraki</button>
      </div>
      {selected !== null && data.items.find((row) => row.id === selected) &&
        <QuestionPanel key={selected} question={data.items.find((row) => row.id === selected)!} onDone={(text) => { setNotice(text); reload(); }} />}
    </>}
  </section>;
}

function QuestionPanel({ question, onDone }: { question: Question; onDone: (message: string) => void }) {
  const base = `product-questions/${question.id}`;
  const [answer, setAnswer] = useState(question.answer?.body ?? "");
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(action: () => Promise<void>, success: string) {
    if (busy) return;
    setBusy(true); setError("");
    try { await action(); onDone(success); }
    catch (reasonError) { setError(reasonError instanceof Error ? reasonError.message : "İşlem tamamlanamadı."); }
    finally { setBusy(false); }
  }

  function saveAnswer(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (answer.trim().length < 2) { setError("Cevap en az 2 karakter olmalıdır."); return; }
    void run(async () => { await adminMutation(`${base}/answer`, { answer: answer.trim() }); }, "Cevap kaydedildi.");
  }

  const canAnswer = question.status === "PENDING" || question.status === "PUBLISHED";
  return <section className="admin-section" aria-label={`Soru ${question.id} ayrıntısı`}>
    <h2>Soru ayrıntısı</h2>
    <p className="admin-note"><strong>{question.productName}</strong> · {statusLabels[question.status]} · Soran: {question.askerDisplay} · {date(question.createdAt)}</p>
    <blockquote>{question.question}</blockquote>
    {question.reason && <p className="admin-note">Not / gerekçe: {question.reason}</p>}
    {error && <p className="admin-alert" role="alert">{error}</p>}

    {canAnswer ? <form onSubmit={saveAnswer}>
      <label>Cevap (mağazada “{brand.name}” adıyla görünür)
        <textarea value={answer} onChange={(event) => setAnswer(event.target.value)} rows={4} maxLength={2000} />
      </label>
      <button type="submit" className="primary-action" disabled={busy}>{question.answer ? "Cevabı güncelle" : "Cevabı kaydet"}</button>
      {question.answer && <small> Önceki metin denetim kaydında saklanır.</small>}
    </form> : <p className="admin-note">Bu durumdaki soru yanıtlanamaz.</p>}

    <div className="admin-actions">
      {(question.status === "PENDING" || question.status === "HIDDEN") &&
        <button type="button" className="primary-action" disabled={busy}
          onClick={() => void run(async () => { await adminMutation(`${base}/publish`, {}); }, "Soru yayımlandı.")}>Yayımla</button>}
    </div>
    {(question.status === "PENDING" || question.status === "PUBLISHED") && <div>
      <label>{question.status === "PENDING" ? "Ret gerekçesi (müşteriye gösterilir)" : "Gizleme gerekçesi (isteğe bağlı)"}
        <input value={reason} onChange={(event) => setReason(event.target.value)} maxLength={300} />
      </label>
      <div className="admin-actions">
        {question.status === "PENDING" && <button type="button" className="table-action" disabled={busy}
          onClick={() => {
            if (reason.trim().length < 3) { setError("Ret gerekçesi en az 3 karakter olmalıdır."); return; }
            void run(async () => { await adminMutation(`${base}/reject`, { reason: reason.trim() }); }, "Soru reddedildi.");
          }}>Reddet</button>}
        {question.status === "PUBLISHED" && <button type="button" className="table-action" disabled={busy}
          onClick={() => void run(async () => { await adminMutation(`${base}/hide`, { reason: reason.trim() }); }, "Soru yayından kaldırıldı.")}>Yayından kaldır</button>}
      </div>
    </div>}
  </section>;
}
