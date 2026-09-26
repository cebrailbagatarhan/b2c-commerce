import { StoreHeader } from "@/app/components/store-header";
import { PasswordResetClient } from "./password-reset-client";

export default async function PasswordResetPage({
  searchParams,
}: {
  searchParams: Promise<{ token?: string | string[] }>;
}) {
  const params = await searchParams;
  const token = Array.isArray(params.token) ? params.token[0] : params.token ?? "";

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <PasswordResetClient token={token} />
      </main>
    </>
  );
}
