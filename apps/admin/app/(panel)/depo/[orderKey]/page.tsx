import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { PickScreen } from "../../../_components/pick-screen";

export const metadata: Metadata = { title: `Sipariş toplama | ${brand.name} Yönetim` };
export default async function Page({ params }: { params: Promise<{ orderKey: string }> }) {
  const { orderKey } = await params;
  return <AdminAccess section="warehouse"><PickScreen key={orderKey} orderKey={orderKey} /></AdminAccess>;
}
