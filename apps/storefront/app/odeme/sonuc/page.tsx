import { StoreHeader } from "@/app/components/store-header";
import { PaymentResult } from "./payment-result";

export default async function PaymentResultPage({
  searchParams,
}: {
  searchParams: Promise<{ siparis?: string }>;
}) {
  const { siparis } = await searchParams;
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="checkout-page">
        <PaymentResult orderKey={typeof siparis === "string" ? siparis : ""} />
      </main>
    </>
  );
}
