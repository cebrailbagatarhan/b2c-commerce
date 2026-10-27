import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { PaymentReconciliationScreen } from "../../_components/payment-reconciliation-screen";

export const metadata: Metadata = { title: `Ödeme uzlaştırma | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="payments"><PaymentReconciliationScreen /></AdminAccess>;
}
