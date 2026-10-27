import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ProductQuestionsScreen } from "../../_components/product-questions-screen";

export const metadata: Metadata = { title: `Soru & Cevap | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="productQuestions"><ProductQuestionsScreen /></AdminAccess>;
}
