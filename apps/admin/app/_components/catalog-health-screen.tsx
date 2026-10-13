"use client";

import Link from "next/link";
import "../health.css";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";
import type { CatalogHealthReport } from "../../lib/health-types";

const severityLabel = { high: "Yüksek", medium: "Orta", low: "Düşük" } as const;

export function CatalogHealthScreen() {
  const { data: report, ...state } = useAdminData<CatalogHealthReport>("catalog-health");
  if (!report) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-catalog-health">
      <div className="admin-section-heading">
        <div><span>Veri kalitesi</span><h1>Katalog sağlığı</h1></div>
        <button className="table-action" type="button" onClick={state.reload}>Yenile</button>
      </div>
      <p className="admin-note">
        Yayındaki {report.publishedProducts} ürün denetlendi; {report.totalIssues} bulgu var. Son hesaplama: {date(report.computedAt)}.
        Sayılar ürün listesindeki süzgeçlerle aynıdır; karta tıklayınca eşleşen ürünler açılır. Bu sayfa yalnız okunur.
      </p>
      <div className="health-grid">
        {report.rules.map((rule) => (
          <article key={rule.code} className={rule.count === 0 ? "ok" : rule.severity === "high" ? "critical" : "warning"}>
            <h3>{rule.title}</h3>
            <strong>{rule.count}</strong>
            <p>{rule.description}</p>
            <span className={`health-pill ${rule.count === 0 ? "ok" : rule.severity === "high" ? "critical" : "warning"}`}>
              {rule.count === 0 ? "Sorun yok" : `Önem: ${severityLabel[rule.severity]}`}
            </span>
            {rule.count > 0 && <Link href={rule.href} prefetch={false}>Ürünleri listele →</Link>}
          </article>
        ))}
      </div>
    </section>
  );
}
