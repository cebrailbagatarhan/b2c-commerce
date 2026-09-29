import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { NotificationsScreen } from "../../_components/notifications-screen";

export const metadata: Metadata = { title: "Bildirimler | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="notifications"><NotificationsScreen /></AdminAccess>;
}
