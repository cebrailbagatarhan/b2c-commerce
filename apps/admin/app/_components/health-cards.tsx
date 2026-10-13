"use client";

import Link from "next/link";
import "../health.css";
import { canAccess } from "../../lib/admin-navigation";
import type { CatalogHealthReport, SystemHealthReport } from "../../lib/health-types";
import { useAdminData } from "./admin-data";
import { useStaff } from "./admin-shell";

function CatalogHealthCard() {
  const { data, error } = useAdminData<CatalogHealthReport>("catalog-health");
  const worst = data?.rules.filter((rule) => rule.count > 0).sort((a, b) => b.count - a.count).slice(0, 3) ?? [];
  return (
    <article>
      <h3>Katalog sağlığı</h3>
      {error && <p role="alert">{error}</p>}
      {data && <>
        <strong className="daily-work-count">{data.totalIssues}</strong>
        <p>{data.totalIssues === 0 ? "Yayındaki ürünlerde veri kalitesi sorunu yok." : `${data.publishedProducts} yayındaki üründe bulgu var.`}</p>
        <ul>{worst.map((rule) => <li key={rule.code}><Link href={rule.href} prefetch={false}>{rule.title}: {rule.count}</Link></li>)}</ul>
      </>}
      <Link href="/katalog-sagligi" prefetch={false}>Katalog sağlığını aç →</Link>
    </article>
  );
}

function SystemHealthCard() {
  const { data, error } = useAdminData<SystemHealthReport>("system-health");
  const problems = data?.checks.filter((check) => check.status !== "ok") ?? [];
  return (
    <article>
      <h3>Sistem durumu {data?.overall === "critical" && <span className="health-badge" role="status">Kritik</span>}</h3>
      {error && <p role="alert">{error}</p>}
      {data && (problems.length === 0
        ? <p>Tüm kuyruklar ve işçiler normal.</p>
        : <ul>{problems.map((check) => <li key={check.key}><Link href={check.href} prefetch={false}>
            <span className={`health-pill ${check.status}`}>{check.status === "critical" ? "Kritik" : "Uyarı"}</span> {check.title}
          </Link></li>)}</ul>)}
      <Link href="/sistem-durumu" prefetch={false}>Sistem durumunu aç →</Link>
    </article>
  );
}

export function HealthCards() {
  const staff = useStaff();
  const showCatalog = canAccess(staff, "catalogHealth");
  const showSystem = canAccess(staff, "systemHealth");
  if (!showCatalog && !showSystem) return null;
  return (
    <section className="admin-section daily-work" aria-label="Sağlık özeti">
      <div className="admin-section-heading"><div><span>Operasyon</span><h2>Sağlık özeti</h2></div></div>
      <div className="daily-work-grid">
        {showCatalog && <CatalogHealthCard />}
        {showSystem && <SystemHealthCard />}
      </div>
    </section>
  );
}
