import { StoreHeader } from "@/app/components/store-header";
import { DemoPayment } from "./demo-payment";

export default async function DemoPaymentPage({
  searchParams,
}: {
  searchParams: Promise<{ siparis?: string }>;
}) {
  const { siparis } = await searchParams;
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="checkout-page">
        <DemoPayment orderKey={typeof siparis === "string" ? siparis : ""} />
      </main>
    </>
  );
}
