import { StoreHeader } from "@/app/components/store-header";
import { AccountDashboard } from "./account-dashboard";

export default function AccountPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <AccountDashboard />
      </main>
    </>
  );
}
