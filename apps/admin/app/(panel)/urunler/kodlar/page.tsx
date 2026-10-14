import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { SkuReviewScreen } from "../../../_components/sku-review-screen";

export const metadata: Metadata = { title: "Kod incelemesi | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="products"><SkuReviewScreen /></AdminAccess>;
}
