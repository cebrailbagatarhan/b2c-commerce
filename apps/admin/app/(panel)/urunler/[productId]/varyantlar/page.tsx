import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { AdminAccess } from "../../../../_components/admin-shell";
import { VariantsScreen } from "../../../../_components/variants-screen";

export const metadata: Metadata = { title: `Varyantlar | ${brand.name} Yönetim` };
export default async function Page({ params }: { params: Promise<{ productId: string }> }) {
  const { productId } = await params;
  if (!/^[1-9][0-9]*$/.test(productId) || !Number.isSafeInteger(Number(productId))) notFound();
  return <AdminAccess section="products"><VariantsScreen key={productId} productId={productId} /></AdminAccess>;
}
