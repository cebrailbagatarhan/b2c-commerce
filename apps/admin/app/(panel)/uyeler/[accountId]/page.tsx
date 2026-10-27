import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { AdminAccess } from "../../../_components/admin-shell";
import { MemberDetailScreen } from "../../../_components/member-detail-screen";

export const metadata: Metadata = { title: `Üye detayı | ${brand.name} Yönetim` };
export default async function Page({ params }: { params: Promise<{ accountId: string }> }) {
  const { accountId } = await params;
  if (!/^[1-9]\d{0,18}$/.test(accountId)) notFound();
  return <AdminAccess section="members"><MemberDetailScreen key={accountId} accountId={accountId} /></AdminAccess>;
}
