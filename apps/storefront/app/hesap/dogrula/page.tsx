import { StoreHeader } from "@/app/components/store-header";
import { VerifyEmailClient } from "./verify-email-client";

export default async function VerifyEmailPage({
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
        <VerifyEmailClient token={token} />
      </main>
    </>
  );
}
