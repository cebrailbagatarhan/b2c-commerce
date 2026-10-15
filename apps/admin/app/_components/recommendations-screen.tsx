"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import "../recommendations.css";
import { adminGet, adminMutation, adminRequest } from "../../lib/admin-client";
import { istanbulDisplay } from "../../lib/promotions";
import { runSummary, type RecommendationOverview, type RecommendationPair, type RecommendationRun } from "../../lib/recommendations";
import { AdminLoadState, useAdminData } from "./admin-data";

export function RecommendationsScreen() {
  const { data, reload, ...state } = useAdminData<RecommendationOverview>("recommendations");
  const [pairs, setPairs] = useState<RecommendationPair[] | null>(null);
  const [query, setQuery] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  const loadPairs = useCallback(async (q: string) => {
    try {
      setPairs(await adminGet<RecommendationPair[]>(`recommendations/pairs?limit=100${q ? `&q=${encodeURIComponent(q)}` : ""}`));
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Çiftler yüklenemedi.");
    }
  }, []);

  useEffect(() => { void loadPairs(""); }, [loadPairs]);

  async function run<T>(action: () => Promise<T>, done: string) {
    if (busy) return;
    setBusy(true);
    setMessage("");
    try {
      await action();
      setMessage(done);
      reload();
      await loadPairs(query);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "İşlem yapılamadı.");
    } finally {
      setBusy(false);
    }
  }

  if (!data) return <AdminLoadState {...state} reload={reload} />;
  const last: RecommendationRun | null = data.lastRun;
  return (
    <section className="admin-section" id="admin-recommendations">
      <div className="admin-section-heading">
        <div><span>Katalog</span><h1>Birlikte alınanlar</h1></div>
        <small>{data.pairCount} çift · {data.hiddenPairCount} gizli</small>
      </div>
      <p className="admin-note">
        Ürün sayfasındaki “Bunu alanlar bunları da aldı” rafı yalnız gerçek, ödenmiş siparişlerden hesaplanır. Bir çift en az {data.minSupport} farklı siparişte
        ve {data.minSupport} farklı müşteri hesabında birlikte alınmadan gösterilmez; böylece tek bir müşterinin sepeti görünmez. Tam iade edilen satırlar sayılmaz.
        Yalnız yayında, fiyatlı ve stokta ürünler gösterilir; elle seçilmiş tamamlayıcı ürünler önce gelir ve tekrarlanmaz. Yeterli veri yoksa raf hiç görünmez.
      </p>
      {message && <div className="admin-alert" role="status">{message}</div>}

      <div className="rec-panel">
        <div className="rec-row">
          <strong>Raf durumu: {data.shelfEnabled ? "Açık" : "Kapalı"}</strong>
          <button type="button" className="table-action" disabled={busy}
            onClick={() => void run(() => adminRequest("recommendations/settings", "PUT", { shelfEnabled: !data.shelfEnabled }),
              data.shelfEnabled ? "Raf tüm ürünlerde kapatıldı." : "Raf açıldı.")}>
            {data.shelfEnabled ? "Rafı tüm mağazada kapat" : "Rafı tüm mağazada aç"}
          </button>
        </div>
        <div className="rec-row">
          <div>
            <strong>Son hesaplama</strong>
            <small>{runSummary(last)}</small>
            {last && <small>{istanbulDisplay(last.finishedAt)}</small>}
            <small>Zamanlanmış hesaplama: {data.jobEnabled ? "açık" : "kapalı (RECOMMENDATIONS_JOB_ENABLED)"}</small>
          </div>
          <button type="button" className="primary-action" disabled={busy}
            onClick={() => void run(() => adminMutation("recommendations/recompute"), "Hesaplama tamamlandı.")}>
            Şimdi hesapla
          </button>
        </div>
      </div>

      <form className="admin-form rec-search" role="search" onSubmit={(event: FormEvent) => { event.preventDefault(); void loadPairs(query.trim()); }}>
        <label>Çiftlerde ara (ürün adı veya slug)
          <input type="search" value={query} maxLength={120} onChange={(event) => setQuery(event.target.value)} />
        </label>
        <button type="submit" className="table-action">Ara</button>
      </form>

      <div className="table-wrap rec-table" tabIndex={0}>
        <table>
          <thead><tr><th>Ürün</th><th>Birlikte alınan</th><th>Destek</th><th>Durum</th><th></th></tr></thead>
          <tbody>
            {(pairs ?? []).map((pair) => (
              <tr key={`${pair.productId}-${pair.relatedProductId}`}>
                <td>{pair.name}<small>{pair.slug}</small></td>
                <td>{pair.relatedName}<small>{pair.relatedSlug}</small></td>
                <td>{pair.supportOrders} sipariş<small>{pair.supportAccounts} müşteri</small></td>
                <td>{pair.hidden ? "Gizli" : "Gösteriliyor"}</td>
                <td>
                  <button type="button" className="table-action" disabled={busy}
                    aria-label={`${pair.name} ve ${pair.relatedName} çiftini ${pair.hidden ? "yeniden göster" : "gizle"}`}
                    onClick={() => void run(
                      () => adminRequest(`recommendations/pairs/${pair.productId}/${pair.relatedProductId}`, "PUT", { hidden: !pair.hidden }),
                      pair.hidden ? "Çift yeniden gösterilecek." : "Çift gizlendi.")}>
                    {pair.hidden ? "Yeniden göster" : "Bu çifti gizle"}
                  </button>
                </td>
              </tr>
            ))}
            {pairs !== null && pairs.length === 0 && <tr><td colSpan={5}>Gösterilecek çift yok. Eşik altındaki birliktelikler hiç saklanmaz.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
