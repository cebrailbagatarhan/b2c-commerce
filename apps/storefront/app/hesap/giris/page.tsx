import { StoreHeader } from "@/app/components/store-header";
import { AccountAccess } from "./account-access";

function safeNext(value: string | string[] | undefined) {
  const candidate = Array.isArray(value) ? value[0] : value;
  if (!candidate || !candidate.startsWith("/") || candidate.startsWith("//")) return null;
  return candidate;
}

export default async function AccountAccessPage({
  searchParams,
}: {
  searchParams: Promise<{ next?: string | string[] }>;
}) {
  const params = await searchParams;
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <AccountAccess nextHref={safeNext(params.next)} />
      </main>
    </>
  );
}
