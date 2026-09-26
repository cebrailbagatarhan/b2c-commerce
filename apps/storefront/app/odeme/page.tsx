import { StoreHeader } from "@/app/components/store-header";
import { CheckoutFlow } from "./checkout-flow";

export default function CheckoutPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="checkout-page">
        <nav className="breadcrumbs" aria-label="Breadcrumb">
          <a href="/">Ana sayfa</a><span>/</span><a href="/sepet">Sepetim</a><span>/</span><span>Checkout</span>
        </nav>
        <CheckoutFlow />
      </main>
    </>
  );
}
