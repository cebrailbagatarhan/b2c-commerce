"use client";

import { Button } from "@29harf/ui";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { StoreHeader } from "@/app/components/store-header";
import { useTestCart } from "@/app/cart/test-cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";

function CartVisual({ product }: { product: DemoProduct }) {
  if (product.imageUrl) {
    return <img className="store-product-image" src={product.imageUrl} alt={product.imageAlt ?? product.name} />;
  }
  return <DemoProductVisual kind={product.visual} tone={product.tone} compact />;
}

export default function CartPage() {
  const { items, itemCount, hydrated, setQuantity, removeItem, clear } = useTestCart();
  const subtotalMinor = items.reduce((sum, line) => sum + line.product.priceMinor * line.quantity, 0);

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="cart-page">
        <div className="storefront__notice"><strong>Test sepeti</strong><span>Sepet bu tarayıcıda kalıcıdır; gerçek sipariş veya ödeme oluşturmaz.</span></div>
        <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="/">Ana sayfa</a><span>/</span><span>Sepetim</span></nav>
        <header className="cart-heading"><div><span>Alışveriş sepeti</span><h1>Sepetim</h1></div>{hydrated && itemCount > 0 && <strong>{itemCount} ürün</strong>}</header>

        {!hydrated ? <div className="cart-loading" aria-busy="true">Sepet yükleniyor…</div> : items.length === 0 ? (
          <section className="cart-empty">
            <span>Sepetin boş</span><h2>Beğendiğin ürünleri sepete ekleyebilirsin.</h2>
            <p>Mağazadaki ürünlerden başlayabilirsin.</p>
            <a className="h29-button h29-button--primary h29-button--md" href="/">Alışverişe dön</a>
          </section>
        ) : (
          <div className="cart-layout">
            <section className="cart-lines" aria-label="Sepetteki ürünler">
              {items.map(({ product, quantity }) => (
                <article className="cart-line" key={product.id}>
                  <a className="cart-line__visual" href={`/urun/${product.slug}`} aria-label={`${product.name} ürününü incele`}>
                    <CartVisual product={product} />
                  </a>
                  <div className="cart-line__info">
                    <span>{product.brand}</span>
                    <h2><a href={`/urun/${product.slug}`}>{product.name}</a></h2>
                    <small>{product.source === "api" ? "Backend katalog ürünü" : "Demo ürün"} · checkout stok doğrulaması bağlı değil</small>
                    <div className="cart-line__controls">
                      <div className="cart-quantity" aria-label={`${product.name} adedi`}>
                        <button type="button" aria-label={`${product.name} adedini azalt`} onClick={() => setQuantity(product.id, quantity - 1)}>−</button>
                        <span aria-live="polite">{quantity}</span>
                        <button type="button" aria-label={`${product.name} adedini artır`} onClick={() => setQuantity(product.id, quantity + 1)}>+</button>
                      </div>
                      <button className="cart-line__remove" type="button" onClick={() => removeItem(product.id)}>Sil</button>
                    </div>
                  </div>
                  <div className="cart-line__price"><small>{quantity} × {formatDemoPrice(product.priceMinor)}</small><strong>{formatDemoPrice(product.priceMinor * quantity)}</strong></div>
                </article>
              ))}
              <button className="cart-clear" type="button" onClick={clear}>Sepeti temizle</button>
            </section>
            <aside className="cart-summary">
              <span>Sipariş özeti</span>
              <div><small>Ara toplam</small><strong>{formatDemoPrice(subtotalMinor)}</strong></div>
              <div><small>Kargo</small><strong>Henüz hesaplanmıyor</strong></div>
              <div className="cart-summary__total"><small>Test toplam</small><strong>{formatDemoPrice(subtotalMinor)}</strong></div>
              <Button size="lg" disabled>Checkout N12’de aktif olacak</Button>
              <p>Gerçek checkout, sunucu fiyatlaması, stok doğrulaması ve ödeme henüz bağlı değil.</p>
            </aside>
          </div>
        )}
      </main>
    </>
  );
}
