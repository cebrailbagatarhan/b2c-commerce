import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../../_components/admin-shell";
import { PickListScreen } from "../../../../_components/pick-list-screen";

export const metadata: Metadata = { title: `Toplama listesi | ${brand.name} Yönetim` };
export default async function Page({ params }: { params: Promise<{ listKey: string }> }) {
  const { listKey } = await params;
  return <AdminAccess section="warehouse"><PickListScreen key={listKey} listKey={listKey} /></AdminAccess>;
}
