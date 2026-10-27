import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { StaffDetailScreen } from "../../../_components/staff-detail-screen";

export const metadata: Metadata = { title: `Personel detayı | ${brand.name} Yönetim` };
export default async function Page({ params }: { params: Promise<{ staffId: string }> }) {
  const { staffId } = await params;
  return <AdminAccess section="staff"><StaffDetailScreen staffId={staffId} /></AdminAccess>;
}
