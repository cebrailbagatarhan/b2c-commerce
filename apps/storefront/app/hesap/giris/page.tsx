import { StoreHeader } from "@/app/components/store-header";
import { AccountAccess } from "./account-access";

export default function AccountAccessPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <AccountAccess />
      </main>
    </>
  );
}
