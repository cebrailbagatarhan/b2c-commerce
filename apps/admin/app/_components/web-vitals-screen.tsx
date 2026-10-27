"use client";

import { useState } from "react";
import "../health.css";
import "../web-vitals.css";
import {
  deviceLabels, formatVital, groupByRoute, metricLabels, metricOrder, ratingClass, ratingLabels, thresholdText, windowLabel,
  worstSeverity, type VitalDevice, type VitalRow, type VitalSummary,
} from "../../lib/web-vitals";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

const devices: VitalDevice[] = ["mobile", "desktop"];

function Cell({ row }: { row: VitalRow | undefined }) {
  if (!row || row.p75 === null || row.rating === null) return <td className="vitals-cell"><span className="vitals-empty">Veri yok</span></td>;
  return (
    <td className="vitals-cell">
      <strong>{formatVital(row.metric, row.p75)}</strong>
      <span className={`health-pill ${ratingClass[row.rating]}`}>{ratingLabels[row.rating]}</span>
      <small>{row.samples} örnek{row.lowSample ? " · az örnek, güvenilmez" : ""}</small>
    </td>
  );
}

export function WebVitalsScreen() {
  const [period, setPeriod] = useState<"24h" | "7d">("24h");
  const { data, ...state } = useAdminData<VitalSummary>(`analytics/web-vitals?window=${period}`);

  const groups = data ? groupByRoute(data.rows).sort((a, b) => worstSeverity(b) - worstSeverity(a) || a.route.localeCompare(b.route, "tr")) : [];
  return (
    <section className="admin-section" id="admin-web-vitals">
      <div className="admin-section-heading">
        <div><span>Performans</span><h1>Saha performansı (web vitals)</h1></div>
        <button className="table-action" type="button" onClick={state.reload}>Yenile</button>
      </div>
      <p className="admin-note">
        Gerçek ziyaretçi tarayıcılarından örneklenen ölçümler. Değer, ziyaretlerin %75'inin altında kaldığı <strong>p75</strong> değeridir; Google'ın iyi / zayıf eşikleri bu değere uygulanır.
        Kimlik, tam adres (URL) veya IP saklanmaz; yalnız rota şablonu, cihaz sınıfı ve saatlik sayaçlar tutulur. Örnekleme oranı düşüktür, p75 saatlik kovalardan hesaplandığı için yaklaşıktır.
      </p>
      <form className="report-filters" onSubmit={(event) => event.preventDefault()}>
        <label>Dönem
          <select value={period} onChange={(event) => setPeriod(event.target.value as "24h" | "7d")}>
            <option value="24h">{windowLabel("24h")}</option>
            <option value="7d">{windowLabel("7d")}</option>
          </select>
        </label>
      </form>
      {!data ? <AdminLoadState {...state} /> : (
        <>
          <p className="admin-note" aria-live="polite">
            {windowLabel(data.window)} · {date(data.from)} – {date(data.generatedAt)} · {groups.length} sayfa tipi. {data.minReliableSamples} örneğin altı güvenilmez sayılır.
          </p>
          {groups.length === 0 ? (
            <p className="admin-note">Bu dönemde henüz örnek yok. Mağaza, örnekleme oranı (<code>STOREFRONT_VITALS_SAMPLE_RATE</code>) kadar ziyareti ölçer; trafik azsa veri birikmesi zaman alır.</p>
          ) : (
            <div className="vitals-routes">
              {groups.map((group) => (
                <article key={group.route} className="vitals-card" aria-labelledby={`vitals-${group.route.replace(/[^a-z0-9]+/gi, "-")}`}>
                  <h2 id={`vitals-${group.route.replace(/[^a-z0-9]+/gi, "-")}`}><code>{group.route}</code></h2>
                  <table className="vitals-table">
                    <thead><tr><th scope="col">Metrik</th>{devices.map((device) => <th scope="col" key={device}>{deviceLabels[device]}</th>)}</tr></thead>
                    <tbody>
                      {metricOrder.filter((metric) => devices.some((device) => group.cells.has(`${metric}:${device}`))).map((metric) => (
                        <tr key={metric}>
                          <th scope="row">{metricLabels[metric]}</th>
                          {devices.map((device) => <Cell key={device} row={group.cells.get(`${metric}:${device}`)} />)}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </article>
              ))}
            </div>
          )}
          <h2 className="vitals-legend-title">Eşikler (Google)</h2>
          <table className="vitals-table vitals-legend">
            <thead><tr><th scope="col">Metrik</th><th scope="col">İyi</th><th scope="col">Zayıf</th></tr></thead>
            <tbody>
              {data.thresholds.map((threshold) => {
                const text = thresholdText(threshold);
                return <tr key={threshold.metric}><th scope="row">{metricLabels[threshold.metric]}</th><td>{text.good}</td><td>{text.poor}</td></tr>;
              })}
            </tbody>
          </table>
          <p className="admin-note">Aradaki değerler "Orta" (Google: geliştirilmeli) sayılır.</p>
        </>
      )}
    </section>
  );
}
