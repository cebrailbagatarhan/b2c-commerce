import { StoreHeader } from "@/app/components/store-header";
import { OrderDetailView } from "./order-detail-view";

export default async function OrderDetailPage({
  params,
}: {
  params: Promise<{ orderKey: string }>;
}) {
  const { orderKey } = await params;
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <OrderDetailView orderKey={orderKey} />
      </main>
    </>
  );
}
