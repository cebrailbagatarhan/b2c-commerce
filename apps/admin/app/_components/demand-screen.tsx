"use client";

import { type DemandForecast } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { quality } from "./admin-format";
import { demandRows } from "../../lib/analytics-export";
import { ReportExportButtons } from "./report-export-buttons";

export function DemandScreen() {
  const { data: demand, ...state } = useAdminData<DemandForecast[]>("analytics/demand-forecast?limit=200");
  if (!demand) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-demand">
          <div className="admin-section-heading">
            <div><span>Ürün talep tahmini</span><h1>SKU bazında talep ve stok kapsama süresi</h1></div>
            <ReportExportButtons name="stok-talep" rows={() => demandRows(demand)} />
          </div>
          <p className="admin-note">CSV, Excel (.xlsx) ve PDF, görüntülenen {demand.length} SKU kaydını içerir (en fazla 200). Yalnız PAID siparişler kullanılır. Hesaplanamayan tahminler boş bırakılır.</p>
          <div className="table-wrap" tabIndex={0}>
            <table>
              <thead><tr><th>SKU / ürün</th><th>7g</th><th>30g</th><th>Stok</th><th>7g tahmin</th><th>Stok gün</th><th>Risk</th><th>Veri</th></tr></thead>
              <tbody>
                {demand.map((row) => (
                  <tr key={row.skuCode}>
                    <td><strong>{row.productName}</strong><small>{row.skuCode}</small></td>
                    <td>{row.units7d}</td>
                    <td>{row.units30d}</td>
                    <td>{row.stockQuantity}</td>
                    <td>{row.forecastUnits7d ?? "—"}</td>
                    <td>{row.stockCoverDays ?? "—"}</td>
                    <td><span className={`risk risk-${row.stockRisk.toLowerCase()}`}>{row.stockRisk}</span></td>
                    <td>{quality(row.dataQuality)}</td>
                  </tr>
                ))}
                {demand.length === 0 && <tr><td colSpan={8}>Talep tahmini için henüz ödenmiş sipariş verisi yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
  );
}
