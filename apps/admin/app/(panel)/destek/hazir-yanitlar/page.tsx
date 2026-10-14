import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { CannedRepliesScreen } from "../../../_components/canned-replies-screen";

export const metadata: Metadata = { title: "Hazır yanıtlar | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="cannedReplies"><CannedRepliesScreen /></AdminAccess>;
}
