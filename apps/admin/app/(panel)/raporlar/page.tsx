import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SalesReportScreen } from "../../_components/sales-report-screen";

export const metadata: Metadata = { title: "Satış raporları | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="salesReports"><SalesReportScreen /></AdminAccess>;
}
