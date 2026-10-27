import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { CannedRepliesScreen } from "../../../_components/canned-replies-screen";

export const metadata: Metadata = { title: `Hazır yanıtlar | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="cannedReplies"><CannedRepliesScreen /></AdminAccess>;
}
