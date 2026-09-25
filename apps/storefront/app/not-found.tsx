import { StoreHeader } from "@/app/components/store-header";

export default function NotFound() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="storefront">
        <section className="market-section market-section--white" aria-labelledby="not-found-title">
          <div className="market-section__title">
            <div>
              <span>Sayfa bulunamadı</span>
              <h1 id="not-found-title">Aradığın sayfayı bulamadık.</h1>
            </div>
          </div>
          <p>Bağlantı eski olabilir. Mağazaya dönüp ürünleri ve kategorileri keşfedebilirsin.</p>
          <p>
            <a className="h29-button h29-button--primary h29-button--md" href="/">Ana sayfaya dön</a>
            {" "}
            <a className="h29-button h29-button--secondary h29-button--md" href="/arama">Ürün ara</a>
          </p>
        </section>
      </main>
    </>
  );
}
