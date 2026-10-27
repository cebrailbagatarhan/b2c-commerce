import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ProductReviewsScreen } from "../../_components/product-reviews-screen";

export const metadata: Metadata = { title: `Değerlendirmeler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="productReviews"><ProductReviewsScreen /></AdminAccess>;
}
