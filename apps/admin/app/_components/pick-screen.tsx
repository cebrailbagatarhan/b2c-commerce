"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { taskStatus, type FulfilmentScanResult, type FulfilmentTask } from "../../lib/fulfilment";
import "../fulfilment.css";
import { AdminLoadState, useAdminData } from "./admin-data";
import { useStaff } from "./admin-shell";
import { date } from "./admin-format";
import { CarrierShipmentBlock } from "./carrier-shipment-block";

type Feedback = { kind: "idle" | "ok" | "error"; text: string };

export function PickScreen({ orderKey }: { orderKey: string }) {
  const base = `fulfilment/orders/${encodeURIComponent(orderKey)}`;
  const { data, ...state } = useAdminData<FulfilmentTask>(base);
  const staff = useStaff();
  const [view, setView] = useState<FulfilmentTask | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [code, setCode] = useState("");
  const [feedback, setFeedback] = useState<Feedback>({ kind: "idle", text: "Barkodu veya SKU kodunu okutun." });
  const [activeLine, setActiveLine] = useState<number | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const pendingKey = useRef<{ code: string; key: string } | null>(null);
  // true once the carrier integration is known to be in charge (hides the manual shipment entry link)
  const [carrierEnabled, setCarrierEnabled] = useState(false);

  useEffect(() => { if (data) setView(data); }, [data]);
  const current = view ?? data;
  const mine = current?.task.assigneeStaffId === staff.id;
  const picking = current?.task.status === "TOPLANIYOR" && mine;
  // Keep the cursor in the scan field (re-focus once the input is enabled again after each request).
  useEffect(() => { if (picking && !busy) input.current?.focus(); }, [picking, busy]);

  async function act(path: string, body: unknown) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      setView(await adminMutation<FulfilmentTask>(`${base}/${path}`, body));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "İşlem başarısız.");
    } finally {
      setBusy(false);
    }
  }

  async function scan(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const value = code.trim();
    if (!value || busy || !current) return;
    // Reuse the request id when the previous attempt for the same code never got an HTTP answer.
    const key = pendingKey.current?.code === value ? pendingKey.current.key : crypto.randomUUID();
    pendingKey.current = { code: value, key };
    setBusy(true);
    try {
      const result = await adminMutation<FulfilmentScanResult>(`${base}/scan`, { requestKey: key, code: value, quantity: 1 });
      pendingKey.current = null;
      setView(result.view);
      setActiveLine(result.line.lineNo);
      setFeedback({ kind: "ok", text: `✓ ${result.line.productName}: ${result.line.picked}/${result.line.quantity}` });
      if (typeof navigator !== "undefined" && "vibrate" in navigator) navigator.vibrate?.(60);
    } catch (reason) {
      const status = (reason as { status?: number }).status;
      if (status) pendingKey.current = null;
      setFeedback({ kind: "error", text: reason instanceof Error ? reason.message : "Okutma başarısız." });
      if (typeof navigator !== "undefined" && "vibrate" in navigator) navigator.vibrate?.([120, 60, 120]);
    } finally {
      setCode("");
      setBusy(false);
    }
  }

  if (!current) return <AdminLoadState {...state} />;
  const allPicked = current.lines.every((line) => line.picked >= line.quantity);
  const total = current.lines.reduce((sum, line) => sum + line.quantity, 0);
  const done = current.lines.reduce((sum, line) => sum + Math.min(line.picked, line.quantity), 0);
  const version = current.task.version;
  const status = current.task.status;

  return (
    <div className="wh-stack">
      <section className="admin-section">
        <Link href="/depo">← Depo kuyruğu</Link>
        <div className="admin-section-heading">
          <div><span>Sipariş toplama</span><h1>{orderKey}</h1></div>
          <span className="wh-badge">{taskStatus[status] ?? status}</span>
        </div>
        <p>Sorumlu: {current.task.assigneeEmail ?? "Atanmadı"} · Toplanan {done}/{total} adet</p>
        <div className="wh-progress" data-complete={allPicked} role="progressbar" aria-label="Sipariş toplama ilerlemesi" aria-valuemin={0} aria-valuemax={total} aria-valuenow={done}>
          <span style={{ width: `${total ? Math.round((done / total) * 100) : 0}%` }} />
        </div>
        {!current.eligible && <p className="admin-alert" role="alert">Bu sipariş toplama için uygun değil (iptal edilmiş, ödenmemiş veya sevk edilmiş).</p>}
        {error && <p className="admin-alert" role="alert">{error}</p>}
        <div className="wh-actions">
          {status === "BEKLIYOR" && current.eligible && (
            <button className="primary-action" type="button" disabled={busy} onClick={() => void act("claim", { version })}>Toplamaya başla</button>
          )}
          {status === "TOPLANIYOR" && mine && (
            <button className="primary-action" type="button" disabled={busy || !allPicked} onClick={() => void act("complete-pick", { version })}>Toplamayı tamamla</button>
          )}
          {status === "TOPLANDI" && mine && (
            <button className="primary-action" type="button" disabled={busy} onClick={() => void act("pack", { version })}>Paketlendi olarak işaretle</button>
          )}
          {(status === "TOPLANIYOR" || status === "TOPLANDI") && (mine || staff.roles.some((role) => role === "ADMIN" || role === "MANAGEMENT")) && (
            <button className="table-action" type="button" disabled={busy} onClick={() => void act("release", { version })}>Siparişi bırak</button>
          )}
          {status === "PAKETLENDI" && current.shipmentHref && !carrierEnabled && (
            <Link className="primary-action" href={current.shipmentHref}>Kargo bilgisini gir</Link>
          )}
          <button className="table-action" type="button" disabled={busy} onClick={state.reload}>Yenile</button>
        </div>
        {status === "PAKETLENDI" && (
          <CarrierShipmentBlock orderKey={orderKey} variant="pick" onEnabledChange={setCarrierEnabled}
            manualFallback={<p className="admin-note">Paket hazır. Kargo firması ve takip numarası sipariş ekranından personel tarafından girilir; sistem kargo firmasına bağlanmaz.</p>} />
        )}
      </section>

      {picking && (
        <section className="admin-section">
          <form className="wh-scan" onSubmit={(event) => void scan(event)}>
            <label>Barkod veya SKU okut
              <input ref={input} value={code} onChange={(event) => setCode(event.target.value)} autoComplete="off" autoCapitalize="off" autoCorrect="off" spellCheck={false} enterKeyHint="done" maxLength={96} disabled={busy} />
            </label>
            <button className="primary-action" type="submit" disabled={busy || !code.trim()}>Okut</button>
          </form>
          <div className="wh-feedback" data-kind={feedback.kind} role={feedback.kind === "error" ? "alert" : "status"} aria-live="polite">{feedback.text}</div>
        </section>
      )}

      <section className="admin-section">
        <h2>Ürünler</h2>
        <ul className="wh-lines">
          {current.lines.map((line) => {
            const complete = line.picked >= line.quantity;
            return (
              <li key={line.lineNo} className="wh-line" data-complete={complete} data-active={activeLine === line.lineNo}>
                <strong>{line.productName}</strong>
                <small>SKU {line.skuCode}{line.barcode ? ` · Barkod ${line.barcode}` : ""}</small>
                <span className="wh-line-count">{line.picked}/{line.quantity}{complete ? " ✓" : ""}</span>
                <div className="wh-progress" data-complete={complete}><span style={{ width: `${Math.min(100, Math.round((line.picked / line.quantity) * 100))}%` }} /></div>
              </li>
            );
          })}
        </ul>
      </section>

      <section className="admin-section">
        <h2>Okutma geçmişi</h2>
        <ol className="ops-timeline">
          {current.scans.map((row) => (
            <li key={row.id}>
              <p>{row.voided ? <s>{row.skuCode} × {row.quantity}</s> : <>{row.skuCode} × {row.quantity}</>}{row.voided ? " (geri alındı)" : ""}</p>
              <small>{row.staffEmail ?? "Eski personel"} · {date(row.createdAt)}</small>
              {picking && !row.voided && <> <button className="table-action" type="button" disabled={busy} onClick={() => void act(`scans/${row.id}/void`, {})}>Geri al</button></>}
            </li>
          ))}
          {!current.scans.length && <li>Henüz okutma yok.</li>}
        </ol>
      </section>
    </div>
  );
}
