import { StoreHeader } from "@/app/components/store-header";
import { AccountAccess } from "./account-access";
import { safeNext } from "@/lib/safe-next";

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
