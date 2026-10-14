import { StoreHeader } from "@/app/components/store-header";
import { EmailChangeLinkClient } from "../eposta-degisikligi-client";

export default async function ConfirmEmailChangePage({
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
        <EmailChangeLinkClient token={token} mode="confirm" />
      </main>
    </>
  );
}
