import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { InvoicesScreen } from "../../_components/invoices-screen";

export const metadata: Metadata = { title: "Faturalar | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="invoices"><InvoicesScreen /></AdminAccess>;
}
