"use client";

import { brand } from "@29harf/ui/brand";
import Link from "next/link";
import { DailyWork } from "./daily-work";
import { HealthCards } from "./health-cards";
import { type Overview } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money } from "./admin-format";
import { useStaff } from "./admin-shell";
import { adminSections, canAccess } from "../../lib/admin-navigation";
import { overviewRows } from "../../lib/analytics-export";
import { ReportExportButtons } from "./report-export-buttons";

export function OverviewData() {
  const { data: overview, ...state } = useAdminData<Overview>("overview");
  if (!overview) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-overview">
          <div className="admin-section-heading">
            <div><span>Canlı operasyon</span><h1>Üye ve satış görünümü</h1></div>
            <ReportExportButtons name="ozet" rows={() => overviewRows(overview)} />
          </div>
          <div className="metric-grid">
            <article><span>Toplam üye</span><strong>{overview.membersTotal}</strong><small>{overview.membersVerified} doğrulanmış</small></article>
            <article><span>Aktif üye · 7 gün</span><strong>{overview.activeMembers7d}</strong><small>{overview.logins7d} başarılı giriş</small></article>
            <article><span>Ödenmiş sipariş · 7 gün</span><strong>{overview.paidOrders7d}</strong><small>{money(overview.revenue7d)}</small></article>
            <article><span>Ciro · 30 gün</span><strong>{money(overview.revenue30d)}</strong><small>{overview.paidOrders30d} ödenmiş sipariş</small></article>
          </div>
          <p className="admin-note">CSV, Excel (.xlsx) ve PDF, görüntülenen özeti içerir. Tutarlar ödenmiş sipariş toplamlarıdır; net kâr değildir.</p>
        </section>
  );
}

export function OverviewScreen() {
  const staff = useStaff();
  const sections = adminSections.filter((item) => item.id !== "overview" && canAccess(staff, item.id));
  return <>
    <DailyWork />
    <HealthCards />
    {canAccess(staff, "members") ? <OverviewData /> : <section className="admin-section"><div className="admin-section-heading"><div><span>{brand.name}</span><h1>Çalışma alanınız</h1></div></div><p className="admin-note">İşlem yapmak için bir bölüm seçin.</p></section>}
    <div className="admin-shortcuts" aria-label="Bölüm kısayolları">
      {sections.map((item) => <Link href={item.href} key={item.id} prefetch={false}><strong>{item.label}</strong><span>{item.description}</span></Link>)}
    </div>
  </>;
}
