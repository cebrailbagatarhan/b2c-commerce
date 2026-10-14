import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ProductReviewsScreen } from "../../_components/product-reviews-screen";

export const metadata: Metadata = { title: "Değerlendirmeler | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="productReviews"><ProductReviewsScreen /></AdminAccess>;
}
