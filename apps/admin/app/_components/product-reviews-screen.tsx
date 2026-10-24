"use client";

import { brand } from "@29harf/ui/brand";
import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

type Reply = { author: string; body: string; repliedAt: string; updatedAt: string | null };
type Review = {
  id: number; key: string; productId: number; productSlug: string; productName: string; rating: number;
  title: string | null; body: string | null; reviewerDisplay: string;
  status: "PENDING" | "PUBLISHED" | "REJECTED" | "HIDDEN"; reason: string | null;
  createdAt: string; publishedAt: string | null; moderatedAt: string | null;
  skuCode: string; orderKey: string; fullyRefunded: boolean; countsTowardRating: boolean; reply: Reply | null;
};
type Queue = { items: Review[]; page: number; size: number; totalItems: number; counts: Record<string, number> };

const statusLabels: Record<string, string> = {
  PENDING: "Bekliyor", PUBLISHED: "Yayında", REJECTED: "Reddedildi", HIDDEN: "Gizli",
};

export function ProductReviewsScreen() {
  const [status, setStatus] = useState("PENDING");
  const [product, setProduct] = useState("");
  const [productInput, setProductInput] = useState("");
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<number | null>(null);
  const query = new URLSearchParams({ status, productSlug: product, page: String(page), size: "25" });
  const fresh = useAdminData<Queue>(`product-reviews?${query}`);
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
    <div className="admin-section-heading"><div><span>Mağaza içeriği</span><h1>Değerlendirmeler</h1></div></div>
    <p className="admin-note">Yalnız ürünü satın alıp teslim alan müşteriler değerlendirme yazar. Değerlendirmeler siz yayımlayana kadar mağazada görünmez ve ortalamaya girmez. Satırı tamamen iade edilen alışverişin değerlendirmesi yayında olsa bile mağazada ve ortalamada görünmez. Yazanın kimliği bu ekranda gösterilmez; yanıtlar mağazada “{brand.name}” adıyla yayımlanır.</p>
    <div className="admin-actions" role="group" aria-label="Değerlendirme durumu">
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
    </form>
    {notice && <p className="admin-note" role="status">{notice}</p>}
    {!data ? <AdminLoadState {...load} /> : <>
      <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Puan</th><th>Değerlendirme</th><th>Ürün</th><th>Yazan</th><th>Durum</th><th>Tarih</th><th>İşlem</th></tr></thead><tbody>
        {data.items.map((row) => <tr key={row.id}>
          <td>{row.rating}/5</td>
          <td>{row.title && <strong>{row.title}</strong>}{row.body ? (row.body.length > 140 ? `${row.body.slice(0, 140)}…` : row.body) : (!row.title && "Yalnız puan")}{row.reply && <small>Yanıtlandı</small>}</td>
          <td><Link href={`/urunler/${row.productId}`}>{row.productName}</Link><small>{row.productSlug}</small></td>
          <td>{row.reviewerDisplay}</td>
          <td>{statusLabels[row.status]}{row.status === "PUBLISHED" && !row.countsTowardRating && <small>İade nedeniyle puana sayılmıyor</small>}</td>
          <td>{date(row.createdAt)}</td>
          <td><button type="button" className="table-action" onClick={() => setSelected(selected === row.id ? null : row.id)}>{selected === row.id ? "Kapat" : "Aç"}</button></td>
        </tr>)}
        {data.items.length === 0 && <tr><td colSpan={7}>Bu süzgeçte değerlendirme yok.</td></tr>}
      </tbody></table></div>
      <div className="ops-pagination">
        <button type="button" disabled={page === 0} onClick={() => setPage((value) => value - 1)}>Önceki</button>
        <span>Sayfa {page + 1} · {data.totalItems} kayıt</span>
        <button type="button" disabled={(page + 1) * data.size >= data.totalItems} onClick={() => setPage((value) => value + 1)}>Sonraki</button>
      </div>
      {selected !== null && data.items.find((row) => row.id === selected) &&
        <ReviewPanel key={selected} review={data.items.find((row) => row.id === selected)!} onDone={(text) => { setNotice(text); reload(); }} />}
    </>}
  </section>;
}

function ReviewPanel({ review, onDone }: { review: Review; onDone: (message: string) => void }) {
  const base = `product-reviews/${review.id}`;
  const [reply, setReply] = useState(review.reply?.body ?? "");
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

  function saveReply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (reply.trim().length < 2) { setError("Yanıt en az 2 karakter olmalıdır."); return; }
    void run(async () => { await adminMutation(`${base}/reply`, { reply: reply.trim() }); }, "Yanıt kaydedildi.");
  }

  const canReply = review.status === "PENDING" || review.status === "PUBLISHED";
  return <section className="admin-section" aria-label={`Değerlendirme ${review.id} ayrıntısı`}>
    <h2>Değerlendirme ayrıntısı</h2>
    <p className="admin-note"><strong>{review.productName}</strong> · {review.rating}/5 · {statusLabels[review.status]} · Yazan: {review.reviewerDisplay} · {date(review.createdAt)}</p>
    <p className="admin-note">Satın alma kaydı: sipariş {review.orderKey}, SKU {review.skuCode}.{review.fullyRefunded && " Bu satır tamamen iade edilmiş; değerlendirme mağazada gösterilmez ve ortalamaya girmez."}</p>
    {review.title && <p><strong>{review.title}</strong></p>}
    {review.body ? <blockquote>{review.body}</blockquote> : <p className="admin-note">Yalnız puan verilmiş, yorum yazılmamış.</p>}
    {review.reason && <p className="admin-note">Not / gerekçe: {review.reason}</p>}
    {error && <p className="admin-alert" role="alert">{error}</p>}

    {canReply ? <form onSubmit={saveReply}>
      <label>Mağaza yanıtı (mağazada “{brand.name}” adıyla görünür)
        <textarea value={reply} onChange={(event) => setReply(event.target.value)} rows={3} maxLength={1000} />
      </label>
      <button type="submit" className="primary-action" disabled={busy}>{review.reply ? "Yanıtı güncelle" : "Yanıtı kaydet"}</button>
      {review.reply && <small> Önceki metin denetim kaydında saklanır.</small>}
    </form> : <p className="admin-note">Bu durumdaki değerlendirme yanıtlanamaz.</p>}

    <div className="admin-actions">
      {(review.status === "PENDING" || review.status === "HIDDEN") &&
        <button type="button" className="primary-action" disabled={busy}
          onClick={() => void run(async () => { await adminMutation(`${base}/publish`, {}); }, "Değerlendirme yayımlandı.")}>Yayımla</button>}
    </div>
    {(review.status === "PENDING" || review.status === "PUBLISHED") && <div>
      <label>{review.status === "PENDING" ? "Ret gerekçesi (müşteriye gösterilir)" : "Gizleme gerekçesi (isteğe bağlı)"}
        <input value={reason} onChange={(event) => setReason(event.target.value)} maxLength={300} />
      </label>
      <div className="admin-actions">
        {review.status === "PENDING" && <button type="button" className="table-action" disabled={busy}
          onClick={() => {
            if (reason.trim().length < 3) { setError("Ret gerekçesi en az 3 karakter olmalıdır."); return; }
            void run(async () => { await adminMutation(`${base}/reject`, { reason: reason.trim() }); }, "Değerlendirme reddedildi.");
          }}>Reddet</button>}
        {review.status === "PUBLISHED" && <button type="button" className="table-action" disabled={busy}
          onClick={() => void run(async () => { await adminMutation(`${base}/hide`, { reason: reason.trim() }); }, "Değerlendirme yayından kaldırıldı.")}>Yayından kaldır</button>}
      </div>
    </div>}
  </section>;
}
