import { redirect } from "next/navigation";

export default async function LegacyStockRedirect({
  params,
}: {
  params: Promise<{ code: string }>;
}) {
  const { code } = await params;
  redirect(`/arama?q=${encodeURIComponent(code)}`);
}
