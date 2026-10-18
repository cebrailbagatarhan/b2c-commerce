"use client";

import { useState } from "react";
import { adminMutation, type InvoiceCreditOverview, type InvoiceCreditRow } from "../../lib/admin-client";
import { useAdminData } from "./admin-data";
import { date, money } from "./admin-format";

const documentLabels: Record<string, string> = {
  PENDING: "Sırada", IN_PROGRESS: "Düzenleniyor", ISSUED: "Düzenlendi", REJECTED: "Reddedildi",
  FAILED: "Hata, yeniden denenecek", DEAD: "Başarısız (DEAD)", CANCELLED: "İptal edildi",
};
const kindLabels: Record<string, string> = { RETURN: "İade faturası", CANCEL: "İptal belgesi" };

/**
 * İade faturaları (RETURN) ve iptal belgeleri (CANCEL) for /faturalar. Same roles and the same
 * issue / retry / download actions as the sales invoice table above; the amounts come from the refund or
 * order snapshot on the server, so no amount is ever sent from here.
 */
export function InvoiceCreditDocuments() {
  const { data, loading, error: loadError, reload } = useAdminData<InvoiceCreditOverview>("credit-documents?limit=200");
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function act(id: string, path: string, fallback: string, done: string) {
    if (busy) return;
    setBusy(id); setError(""); setNotice("");
    try { await adminMutation(path, {}); setNotice(done); reload(); }
    catch (e) { setError(e instanceof Error ? e.message : fallback); }
    finally { setBusy(null); }
  }

  return <section className="admin-section" aria-labelledby="credit-documents-heading">
    <div className="admin-section-heading"><div><span>E-fatura / e-arşiv</span><h2 id="credit-documents-heading">İade faturaları ve iptal belgeleri</h2></div></div>
    {error && <p className="admin-alert" role="alert">{error}</p>}
    {notice && <p className="admin-note" role="status">{notice}</p>}
    {!data && (loading
      ? <p className="admin-note" role="status">İade ve iptal belgeleri yükleniyor…</p>
      : <><p className="admin-alert" role="alert">{loadError || "İade ve iptal belgeleri yüklenemedi."}</p><button type="button" className="table-action" onClick={reload}>Tekrar dene</button></>)}
    {data && <>
      <p className="admin-note" id="credit-provider-note">{data.message}</p>
      <p className="admin-note">İade faturası yalnız başarıyla tamamlanmış ürün iadesi ve düzenlenmiş satış faturası için, iptal belgesi yalnız iptal edilmiş ve faturası düzenlenmiş sipariş için düzenlenebilir. Satırlar ve KDV iadenin/siparişin kayıtlarından alınır. İyi niyet iadeleri listelenmez.{data.autoIssue ? " Otomatik kuyruğa alma açık (yalnız iade faturası)." : " Otomatik kuyruğa alma kapalı."}</p>
      <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Tür</th><th>Sipariş</th><th>Tutar</th><th>Belge</th><th>İşlem</th></tr></thead><tbody>
        {data.items.map((row) => <CreditRowView key={`${row.kind}:${row.reference}`} row={row} issuanceEnabled={data.issuanceEnabled} busy={busy} onAct={act} />)}
        {data.items.length === 0 && <tr><td colSpan={5}>İade faturası veya iptal belgesi gerektiren kayıt yok.</td></tr>}
      </tbody></table></div>
    </>}
  </section>;
}

function CreditRowView({ row, issuanceEnabled, busy, onAct }: {
  row: InvoiceCreditRow; issuanceEnabled: boolean; busy: string | null;
  onAct: (id: string, path: string, fallback: string, done: string) => Promise<void>;
}) {
  const label = kindLabels[row.kind] ?? row.kind;
  const issueId = `issue:${row.kind}:${row.reference}`;
  const retryId = `retry:${row.documentKey ?? ""}`;
  const issuePath = row.kind === "RETURN"
    ? `credit-documents/refunds/${encodeURIComponent(row.reference)}/issue`
    : `credit-documents/orders/${encodeURIComponent(row.reference)}/cancellation/issue`;
  return <tr>
    <td>{label}{row.kind === "RETURN" && <small>İade ödemesi tamamlandı</small>}</td>
    <td>{row.orderKey}</td>
    <td>{money(row.amount)}</td>
    <td>
      {row.documentStatus ? documentLabels[row.documentStatus] ?? row.documentStatus : "Belge yok"}
      {row.documentNumber && <small>No: {row.documentNumber}</small>}
      {row.ettn && <small>ETTN: {row.ettn}</small>}
      {row.originalDocumentNumber && <small>Satış faturası: {row.originalDocumentNumber}</small>}
      {row.errorClass && row.documentStatus !== "ISSUED" && <small>Hata sınıfı: {row.errorClass}{row.errorCode ? ` (${row.errorCode})` : ""}</small>}
      {row.attempts != null && row.attempts > 0 && row.documentStatus !== "ISSUED" && <small>Deneme: {row.attempts}</small>}
      {row.issuedAt && <small>{date(row.issuedAt)}</small>}
    </td>
    <td><div className="invoice-row-actions">
      {row.canIssue && (issuanceEnabled
        ? <button type="button" className="table-action" disabled={busy !== null}
            onClick={() => void onAct(issueId, issuePath, `${label} isteği oluşturulamadı.`, `${row.orderKey} için ${label.toLocaleLowerCase("tr-TR")} isteği kuyruğa alındı.`)}>
            {busy === issueId ? "Kuyruğa alınıyor…" : `${label} düzenle`}
          </button>
        : <span>Bağlantı bekleniyor.</span>)}
      {!row.canIssue && !row.documentStatus && row.blockedReason && <span>{row.blockedReason}</span>}
      {row.documentStatus === "ISSUED" && row.documentKey && <>
        <a className="table-action" href={`/api/admin/credit-documents/${encodeURIComponent(row.documentKey)}/document?format=pdf`} download>PDF indir</a>
        <a className="table-action" href={`/api/admin/credit-documents/${encodeURIComponent(row.documentKey)}/document?format=xml`} download>XML indir</a>
      </>}
      {issuanceEnabled && row.documentKey && ["FAILED", "DEAD", "REJECTED"].includes(row.documentStatus ?? "") &&
        <button type="button" className="table-action" disabled={busy !== null}
          onClick={() => void onAct(retryId, `credit-documents/${encodeURIComponent(row.documentKey!)}/retry`, "Yeniden deneme başlatılamadı.", `${row.orderKey} ${label.toLocaleLowerCase("tr-TR")} yeniden denenecek.`)}>
          {busy === retryId ? "Başlatılıyor…" : "Yeniden dene"}
        </button>}
    </div></td>
  </tr>;
}
