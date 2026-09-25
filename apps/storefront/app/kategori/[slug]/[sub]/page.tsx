import { redirect } from "next/navigation";

export default async function LegacyNestedCategoryRedirect({
  params,
}: {
  params: Promise<{ slug: string; sub: string }>;
}) {
  const { sub } = await params;
  redirect(`/arama?category=${encodeURIComponent(sub)}`);
}
