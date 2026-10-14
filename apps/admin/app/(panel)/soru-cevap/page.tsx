import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ProductQuestionsScreen } from "../../_components/product-questions-screen";

export const metadata: Metadata = { title: "Soru & Cevap | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="productQuestions"><ProductQuestionsScreen /></AdminAccess>;
}
