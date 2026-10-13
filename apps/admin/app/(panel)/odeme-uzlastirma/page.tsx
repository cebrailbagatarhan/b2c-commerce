import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { PaymentReconciliationScreen } from "../../_components/payment-reconciliation-screen";

export const metadata: Metadata = { title: "Ödeme uzlaştırma | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="payments"><PaymentReconciliationScreen /></AdminAccess>;
}
