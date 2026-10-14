"use client";

import Link from "next/link";
import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import { adminGet, adminMutation } from "../../lib/admin-client";
import {
  carrierStatus, isPending, labelHref, safePublicUrl, trackingStatus,
  type CarrierItem, type CarrierOrderView,
} from "../../lib/carrier";
import { date } from "./admin-format";
import { useStaff } from "./admin-shell";

const WRITE_ROLES = ["ADMIN", "MANAGEMENT", "WAREHOUSE"];

/**
 * Carrier shipment block for /depo/[orderKey] and the order detail page. With no carrier configured
 * (or when the status cannot be read) it renders {@code manualFallback}, i.e. the unchanged manual
 * shipment entry. Staff roles are only a UI hint; the backend enforces every action.
 */
export function CarrierShipmentBlock({ orderKey, manualFallback = null, variant, onEnabledChange }: {
  orderKey: string;
  manualFallback?: ReactNode;
  variant: "pick" | "order";
  /** Tells the parent whether the carrier flow (true) or the manual entry (false) is in charge. */
  onEnabledChange?: (enabled: boolean) => void;
}) {
  const staff = useStaff();
  const canWrite = staff.roles.some((role) => WRITE_ROLES.includes(role));
  const base = `carrier-shipments/orders/${encodeURIComponent(orderKey)}`;
  const [view, setView] = useState<CarrierOrderView | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [parcels, setParcels] = useState("1");
  const [desi, setDesi] = useState("");
  const [weight, setWeight] = useState("");

  const load = useCallback(async (signal?: AbortSignal) => {
    try {
      const next = await adminGet<CarrierOrderView>(base, signal);
      if (signal?.aborted) return;
      setView(next);
      setFailed(false);
    } catch {
      if (!signal?.aborted) setFailed(true);
    } finally {
      if (!signal?.aborted) setLoaded(true);
    }
  }, [base]);

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load]);

  const enabled = loaded && !failed && !!view?.gateway?.enabled;
  useEffect(() => { if (loaded) onEnabledChange?.(enabled); }, [loaded, enabled, onEnabledChange]);

  // Creation runs in a background job: follow it until the shipment leaves the queue.
  const waiting = view?.items?.some(isPending) ?? false;
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => void load(), 4000);
    return () => clearInterval(timer);
  }, [waiting, load]);

  async function act(path: string, body?: unknown) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      setView(await adminMutation<CarrierOrderView>(`${base}/${path}`, body));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "İşlem başarısız.");
    } finally {
      setBusy(false);
    }
  }

  function ship(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const body: { parcelCount: number; desi?: number; weightKg?: number } = { parcelCount: Number(parcels) || 1 };
    if (desi.trim()) body.desi = Number(desi.replace(",", "."));
    if (weight.trim()) body.weightKg = Number(weight.replace(",", "."));
    void act("ship", body);
  }

  if (!loaded) return variant === "order" ? null : <p role="status">Kargo durumu yükleniyor…</p>;
  if (failed || !view || !view.gateway?.enabled) return <>{manualFallback}</>;

  const Wrapper = variant === "order" ? "section" : "div";
  return (
    <Wrapper className={variant === "order" ? "admin-section" : undefined} aria-label="Kargo sevkiyatı">
      <h2>Kargo sevkiyatı</h2>
      <p className="admin-note">Kargo firması: {view.gateway.displayName}</p>
      {error && <p className="admin-alert" role="alert">{error}</p>}
      {view.items.map((item) => (
        <ItemCard key={item.packageKey} item={item} orderKey={orderKey} canWrite={canWrite} busy={busy}
          onRetry={() => void act(`packages/${encodeURIComponent(item.packageKey)}/retry`)}
          onCancel={() => void act(`packages/${encodeURIComponent(item.packageKey)}/cancel`)} />
      ))}
      {canWrite && view.canRequest && (
        <form className="ops-form" onSubmit={ship}>
          <label>Koli sayısı
            <input type="number" min={1} max={99} value={parcels} onChange={(event) => setParcels(event.target.value)} required />
          </label>
          <label>Desi
            <input inputMode="decimal" value={desi} onChange={(event) => setDesi(event.target.value)} maxLength={8} />
          </label>
          <label>Ağırlık (kg)
            <input inputMode="decimal" value={weight} onChange={(event) => setWeight(event.target.value)} maxLength={9} />
          </label>
          <button className="primary-action" type="submit" disabled={busy || (!desi.trim() && !weight.trim())}>Kargoya ver</button>
          <p className="admin-note">Desi veya ağırlıktan en az biri gerekir. Adres, siparişin kayıtlı teslimat adresinden alınır.</p>
        </form>
      )}
      {!canWrite && <p className="admin-note">Bu bölüm sizin rolünüzde yalnız okunur.</p>}
      {!view.packed && !view.items.length && <p className="admin-note">Kargoya vermeden önce sipariş paketlenmiş olmalıdır.</p>}
      {variant === "pick" && <p><Link href={`/siparisler/${encodeURIComponent(orderKey)}`}>Sipariş ekranını aç</Link></p>}
    </Wrapper>
  );
}

function ItemCard({ item, orderKey, canWrite, busy, onRetry, onCancel }: {
  item: CarrierItem; orderKey: string; canWrite: boolean; busy: boolean; onRetry: () => void; onCancel: () => void;
}) {
  const publicUrl = safePublicUrl(item.publicTrackingUrl);
  return (
    <article className="wh-line" aria-label={`Paket ${item.packageKey}`}>
      <strong>Paket {item.packageKey} · {carrierStatus[item.status] ?? item.status}</strong>
      <small>
        {item.parcelCount} koli{item.desi != null ? ` · ${item.desi} desi` : ""}{item.weightKg != null ? ` · ${item.weightKg} kg` : ""}
        {item.trackingNumber ? ` · Takip no: ${item.trackingNumber}` : ""}
      </small>
      {item.trackingStatus && <small>Son durum: {trackingStatus[item.trackingStatus] ?? item.trackingStatus}</small>}
      {item.lastError && item.status !== "CREATED" && item.status !== "CANCELLED" && (
        <small>Son hata: {item.lastError}{item.outcomeUnknown ? " (sonuç belirsiz; yeniden denemeden önce kargo firmasına sorulur)" : ""}</small>
      )}
      <div className="wh-actions">
        {canWrite && item.labelAvailable && (
          <a className="primary-action" href={labelHref(orderKey, item.packageKey)} target="_blank" rel="noopener noreferrer">
            Etiketi aç / yazdır ({item.labelFormat})
          </a>
        )}
        {publicUrl && <a className="table-action" href={publicUrl} target="_blank" rel="noopener noreferrer">Kargo firmasının takip sayfası</a>}
        {canWrite && item.canRetry && <button className="table-action" type="button" disabled={busy} onClick={onRetry}>Kargo kaydını yeniden dene</button>}
        {canWrite && item.canCancel && <button className="table-action" type="button" disabled={busy} onClick={onCancel}>Kargoyu iptal et</button>}
      </div>
      {item.status === "DEAD" && (
        <p className="admin-note">Kargo kaydı oluşturulamadı. Gerekirse <Link href={`/siparisler/${encodeURIComponent(orderKey)}`}>sipariş ekranından</Link> kargo bilgisi elle girilebilir.</p>
      )}
      {item.events.length > 0 && (
        <ol className="ops-timeline" aria-label="Kargo hareketleri">
          {item.events.map((event, index) => (
            <li key={`${event.occurredAt}-${index}`}>
              <p>{trackingStatus[event.status] ?? event.label}{event.location ? ` · ${event.location}` : ""}</p>
              <small>{date(event.occurredAt)}{event.source === "DEMO" ? " · demo olay" : ""}</small>
            </li>
          ))}
        </ol>
      )}
    </article>
  );
}
