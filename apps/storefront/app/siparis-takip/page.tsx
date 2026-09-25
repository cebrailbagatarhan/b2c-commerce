import { StoreHeader } from "@/app/components/store-header";

export default function OrderTrackingPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <header className="search-heading">
          <span>Sipariş</span>
          <h1>Sipariş takibi</h1>
          <p>Sipariş geçmişi ve kargo takibi müşteri hesabında tek yerde tutulur.</p>
        </header>
        <section className="account-section">
          <div className="account-section__heading"><div><span>Hesabım</span><h2>Siparişlerine git</h2></div></div>
          <p>Giriş yaptıktan sonra sipariş durumlarını, paket ve takip bilgilerini hesabından görüntüleyebilirsin.</p>
          <a className="h29-button h29-button--primary h29-button--md" href="/hesabim">Hesabımı aç</a>
        </section>
      </main>
    </>
  );
}
