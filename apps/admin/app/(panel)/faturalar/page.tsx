import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { InvoicesScreen } from "../../_components/invoices-screen";

export const metadata: Metadata = { title: `Faturalar | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="invoices"><InvoicesScreen /></AdminAccess>;
}
