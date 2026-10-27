"use client";

import { useCallback, useEffect, useState } from "react";
import { Button } from "@29harf/ui";
import {
  accountGet,
  accountMutation,
  type OrderDetail,
} from "@/lib/account-client";
import { saleUnitLabel } from "@/lib/sale-unit";
import { carrierUrl, entriesForPackage } from "@/lib/tracking-timeline";
import { ReorderPanel } from "./reorder-panel";

function money(value: number) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value);
}

export function OrderDetailView({ orderKey }: { orderKey: string }) {
  const [detail, setDetail] = useState<OrderDetail | null>(null);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [copyStatus, setCopyStatus] = useState("");

  const load = useCallback(async () => {
    try {
      setDetail(await accountGet<OrderDetail>(`orders/${encodeURIComponent(orderKey)}`));
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = `/hesap/giris?next=${encodeURIComponent(window.location.pathname)}`;
        return;
      }
      setMessage(status === 404 ? "Sipariş bulunamadı." : "Sipariş yüklenemedi.");
    }
  }, [orderKey]);

  useEffect(() => {
    void load();
  }, [load]);

  async function cancel() {
    if (!detail?.cancellationAllowed || busy) return;
    if (!window.confirm("Ödeme bekleyen bu siparişi iptal etmek istiyor musun?")) return;
    setBusy(true);
    setMessage("");
    try {
      const updated = await accountMutation<OrderDetail>(
        `orders/${encodeURIComponent(orderKey)}/cancel`,
        "POST",
      );
      if (updated) setDetail(updated);
      setMessage("Sipariş iptal edildi.");
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Sipariş iptal edilemedi.");
    } finally {
      setBusy(false);
    }
  }

  async function copyOrderReference() {
    if (!detail) return;
    try {
      await navigator.clipboard.writeText(detail.order.orderKey);
      setCopyStatus("Sipariş numarası kopyalandı.");
    } catch {
      setCopyStatus("Kopyalanamadı. Sipariş numarasını seçerek kopyalayabilirsin.");
    }
  }

  if (!detail) {
    return <div className="account-loading" aria-busy="true">{message || "Sipariş yükleniyor…"}</div>;
  }

  return (
    <div className="order-detail">
      <nav className="breadcrumbs" aria-label="Breadcrumb">
        <a href="/hesabim">Hesabım</a><span>/</span><span>{detail.order.orderKey}</span>
      </nav>

      <header className="account-dashboard__hero">
        <div>
          <span>Sipariş</span>
          <h1>{detail.order.orderKey}</h1>
          <Button variant="secondary" onClick={() => void copyOrderReference()}>
            Sipariş numarasını kopyala
          </Button>
          <span role="status" aria-live="polite" data-testid="order-copy-status">{copyStatus}</span>
          <p>
            {new Date(detail.order.createdAt).toLocaleString("tr-TR")} ·
            {" "}{detail.order.status} · {detail.order.fulfilmentStatus}
          </p>
        </div>
        <strong>{money(detail.order.grandTotal)}</strong>
      </header>

      {message && <p className="account-message" role="status">{message}</p>}

      {detail.processing && <p className="account-message" role="status" data-testid="order-processing">{detail.processing.message}</p>}
      {detail.invoice && <section className="account-section"><div className="account-section__heading"><div><span>Fatura</span><h2>Fatura durumu</h2></div></div><p data-testid="invoice-message">{detail.invoice.message}</p>{detail.invoice.documentAvailable && <p><a data-testid="invoice-download" href={`/api/account/orders/${encodeURIComponent(detail.order.orderKey)}/invoice/document`} download>Faturayı indir (PDF) →</a></p>}
        {(detail.creditDocuments ?? []).map((credit) => <div key={credit.documentKey} data-testid="credit-document"><h3>{credit.title} · {money(credit.amount)}</h3><p>{credit.message}</p>{credit.documentAvailable && <p><a data-testid="credit-document-download" href={`/api/account/orders/${encodeURIComponent(detail.order.orderKey)}/credit-documents/${encodeURIComponent(credit.documentKey)}/document`} download>Belgeyi indir (PDF) →</a></p>}</div>)}</section>}

      <section className="account-section">
        <div className="account-section__heading">
          <div><span>Ürünler</span><h2>Sipariş satırları</h2></div>
          <strong>{detail.lines.length}</strong>
        </div>
        <div className="order-line-list">
          {detail.lines.map((line) => (
            <article key={line.lineNo}>
              <div>
                <a href={`/urun/${line.productSlug}`}>{line.productName}</a>
                <small>SKU {line.skuCode} · {line.quantity} adet{saleUnitLabel(line.saleUnit, line.packageQuantity) ? ` · ${saleUnitLabel(line.saleUnit, line.packageQuantity)}` : ""}</small>
              </div>
              <strong>{money(line.gross)}</strong>
            </article>
          ))}
        </div>
      </section>

      <section className="account-section">
        <div className="account-section__heading">
          <div><span>Kargo</span><h2>Paketler</h2></div>
          <strong>{detail.shipments.length}</strong>
        </div>
        <div className="shipment-list">
          {detail.shipments.map((shipment) => (
            <article key={shipment.id}>
              <div>
                <span>{shipment.status}</span>
                <strong>{shipment.carrierName}</strong>
                <small>{shipment.trackingNumber ?? "Takip numarası henüz girilmedi."}</small>
              </div>
              {carrierUrl(shipment.trackingUrl) ? (
                <a href={carrierUrl(shipment.trackingUrl)!} target="_blank" rel="noreferrer">Doğrulanmış takip sayfasını aç →</a>
              ) : (
                <small>Taşıyıcı linki girilmedi; sistem link uydurmuyor.</small>
              )}
              {entriesForPackage(detail.tracking, shipment.packageKey).length > 0 && (
                <ol className="order-timeline" aria-label={`${shipment.packageKey} paketi kargo hareketleri`}>
                  {entriesForPackage(detail.tracking, shipment.packageKey).map((entry, index) => (
                    <li key={`${entry.occurredAt}-${index}`}>
                      <span>{new Date(entry.occurredAt).toLocaleString("tr-TR")}</span>
                      <strong>{entry.label}</strong>
                      {entry.location && <small>{entry.location}</small>}
                    </li>
                  ))}
                </ol>
              )}
            </article>
          ))}
          {detail.shipments.length === 0 && <div className="account-empty">Henüz paket/sevkiyat kaydı yok.</div>}
        </div>
      </section>

      <section className="account-section">
        <div className="account-section__heading">
          <div><span>Zaman çizelgesi</span><h2>Sipariş hareketleri</h2></div>
        </div>
        <ol className="order-timeline">
          {detail.events.map((event, index) => (
            <li key={`${event.createdAt}-${index}`}>
              <span>{new Date(event.createdAt).toLocaleString("tr-TR")}</span>
              <strong>{event.message}</strong>
              <small>{event.actorType}</small>
            </li>
          ))}
          {detail.events.length === 0 && <li><strong>Henüz hareket kaydı yok.</strong></li>}
        </ol>
      </section>

      <ReorderPanel orderKey={orderKey} />

      <section className="account-section"><h2>İade işlemleri</h2><a href={`/hesabim/siparis/${encodeURIComponent(orderKey)}/iade`}>İade talebi oluştur veya taleplerimi takip et →</a></section>

      <section className="account-section">
        <div className="account-section__heading">
          <div><span>İşlemler</span><h2>İptal ve destek</h2></div>
        </div>
        {detail.cancellationAllowed ? (
          <Button variant="secondary" disabled={busy} onClick={() => void cancel()}>
            {busy ? "İptal ediliyor…" : "Siparişi iptal et"}
          </Button>
        ) : (
          <p>Bu sipariş otomatik iptal koşullarını karşılamıyor. Sevk edilmiş veya ödemesi sonuçlanmış siparişler buradan iptal edilmez.</p>
        )}
        <p><a href="/yardim">Destek ve yardım merkezi →</a></p>
      </section>
    </div>
  );
}
