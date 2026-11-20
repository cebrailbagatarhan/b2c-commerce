"use client";

import { brand } from "@29harf/ui/brand";
import { useEffect, useRef, useState } from "react";
import { Button } from "@29harf/ui";
import { DiscountRows } from "@/app/components/discount-rows";
import { StoreHeader } from "@/app/components/store-header";
import { useCart } from "@/app/cart/cart-provider";
import type { ServerCartLine } from "@/lib/cart-client";
import { saleUnitLabel } from "@/lib/sale-unit";
import { cartAnnouncement } from "@/lib/cart-announcement";
import { sortCartLines, type CartSortMode } from "@/lib/cart-sort";
import { DeliveryInfo } from "@/app/components/delivery-info";
import { RecentlyViewedRail } from "@/app/components/recently-viewed-rail";

function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value ?? 0);
}

function CartVisual({ line }: { line: ServerCartLine }) {
  if (line.imageUrl) {
    return <img className="store-product-image" src={line.imageUrl} alt={line.productName} />;
  }
  return <span className="h29-product-card__placeholder" aria-label="Ürün görseli alanı">{brand.initials}</span>;
}

export default function CartPage() {
  const { cart, itemCount, hydrated, busy, error, setQuantity, removeItem, clear } = useCart();
  const items = cart?.items ?? [];
  const quote = cart?.quote ?? null;
  const [sortMode, setSortMode] = useState<CartSortMode>("original");
  const displayItems = sortCartLines(items, sortMode);

  // Polite announcement when quantities, totals or applied promotions change after the first render.
  const announcement = hydrated ? cartAnnouncement(itemCount, quote) : "";
  const [announced, setAnnounced] = useState("");
  const previous = useRef<string | null>(null);
  useEffect(() => {
    if (!hydrated) return;
    if (previous.current !== null && previous.current !== announcement) setAnnounced(announcement);
    previous.current = announcement;
  }, [hydrated, announcement]);

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="cart-page">
        <div className="storefront__notice">
          <strong>Kalıcı sepet</strong>
          <span>Ürünlerin bu tarayıcıda saklanır; giriş yaptığında hesabındaki sepetle birleştirilir.</span>
        </div>
        <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="/">Ana sayfa</a><span>/</span><span>Sepetim</span></nav>
        <header className="cart-heading">
          <div><span>Alışveriş sepeti</span><h1>Sepetim</h1></div>
          {hydrated && itemCount > 0 && <strong>{itemCount} ürün</strong>}
        </header>

        {cart?.mergePending && (
          <p className="account-message" role="status">
            Misafir sepetin ürün sınırını aştığı için henüz birleştirilemedi. Ürünlerin korunuyor;
            bu sepetten bazı ürünleri çıkarıp sayfayı yenileyerek birleştirmeyi tamamlayabilirsin.
          </p>
        )}
        {error && <p className="account-message" role="alert">{error}</p>}
        <p className="h29-visually-hidden" role="status" aria-live="polite" aria-atomic="true" data-testid="cart-live">{announced}</p>

        {!hydrated ? <div className="cart-loading" aria-busy="true">Sepet yükleniyor…</div> : items.length === 0 ? (
          <>
          <section className="cart-empty">
            <span>Sepetin boş</span>
            <h2>Beğendiğin ürünleri sepete ekleyebilirsin.</h2>
            <p>Mağazadaki ürünlerden başlayabilirsin.</p>
            <a className="h29-button h29-button--primary h29-button--md" href="/">Alışverişe dön</a>
          </section>
          <RecentlyViewedRail />
          </>
        ) : (
          <div className="cart-layout">
            <section className="cart-lines" aria-label="Sepetteki ürünler">
              {cart?.hasChanges && (
                <div className="storefront__notice">
                  <strong>Sepet güncellendi</strong>
                  <span>Fiyat veya stokta değişiklik var. Aşağıdaki uyarıları kontrol et.</span>
                </div>
              )}

              {items.length > 1 && (
                <div className="cart-line__controls">
                  <label htmlFor="cart-sort">Ürünleri sırala</label>
                  <select
                    id="cart-sort"
                    value={sortMode}
                    onChange={(event) => setSortMode(event.target.value as CartSortMode)}
                  >
                    <option value="original">Sepetteki sıra</option>
                    <option value="name-asc">Ürün adı (A–Z)</option>
                    <option value="name-desc">Ürün adı (Z–A)</option>
                  </select>
                </div>
              )}

              {displayItems.map((line) => (
                <article className="cart-line" key={line.skuCode}>
                  <a className="cart-line__visual" href={`/urun/${line.productSlug}`} aria-label={`${line.productName} ürününü incele`}>
                    <CartVisual line={line} />
                  </a>
                  <div className="cart-line__info">
                    <span>{line.brand ?? brand.name}</span>
                    <h2><a href={`/urun/${line.productSlug}`}>{line.productName}</a></h2>
                    <small>SKU: {line.skuCode} · {line.available ? "Satışa açık" : "Stok/satış durumu değişti"}</small>
                    {saleUnitLabel(line.saleUnit, line.packageQuantity) && (
                      <small className="cart-line__unit">Satış birimi: {saleUnitLabel(line.saleUnit, line.packageQuantity)}</small>
                    )}
                    {line.priceChanged && (
                      <p className="account-message" role="status">
                        Fiyat değişti: sepete eklenirken {money(line.observedUnitPrice)}, güncel {money(line.currentUnitPrice)}.
                      </p>
                    )}
                    {line.stockChanged && (
                      <p className="account-message" role="status">
                        Stok güncellendi. Güncel kullanılabilir stok: {line.availableStock ?? 0}.
                      </p>
                    )}
                    <div className="cart-line__controls">
                      <div className="cart-quantity" aria-label={`${line.productName} adedi`}>
                        <button
                          type="button"
                          aria-label={`${line.productName} adedini azalt`}
                          disabled={busy}
                          onClick={() => void setQuantity(line.skuCode, line.quantity - 1)}
                        >−</button>
                        <span aria-live="polite">{line.quantity}</span>
                        <button
                          type="button"
                          aria-label={`${line.productName} adedini artır`}
                          disabled={busy || line.quantity >= 20}
                          onClick={() => void setQuantity(line.skuCode, line.quantity + 1)}
                        >+</button>
                      </div>
                      <button className="cart-line__remove" type="button" disabled={busy} onClick={() => void removeItem(line.skuCode)}>Sil</button>
                    </div>
                  </div>
                  <div className="cart-line__price">
                    <small>{line.quantity} × {money(line.currentUnitPrice ?? line.observedUnitPrice)}</small>
                    <strong>{money((line.currentUnitPrice ?? line.observedUnitPrice) * line.quantity)}</strong>
                  </div>
                </article>
              ))}
              <button className="cart-clear" type="button" disabled={busy} onClick={() => void clear()}>Sepeti temizle</button>
            </section>

            <aside className="cart-summary">
              <span>Sipariş özeti</span>
              {quote ? (
                <>
                  <div><small>Ürünler</small><strong>{money(quote.merchandiseGross)}</strong></div>
                  <DiscountRows quote={quote} />
                  <div><small>Kargo</small><strong>{quote.shippingGross === 0 ? "Ücretsiz" : money(quote.shippingGross)}</strong></div>
                  <div><small>KDV</small><strong>{money(quote.vatTotal)}</strong></div>
                  <div className="cart-summary__total"><small>Genel toplam</small><strong>{money(quote.grandTotal)}</strong></div>
                </>
              ) : (
                <div className="cart-summary__total">
                  <small>Toplam</small>
                  <strong>Yeniden hesaplama gerekli</strong>
                </div>
              )}
              {cart?.pricingError && <p className="account-message" role="alert">{cart.pricingError}</p>}
              {quote && !cart?.pricingError ? (
                <a className="h29-button h29-button--primary h29-button--lg cart-checkout-link" href="/odeme">Teslimat ve ödemeye geç</a>
              ) : (
                <Button size="lg" disabled>Şu anda devam edilemiyor</Button>
              )}
              <p>Sonraki adımda adresini ve teslimat seçimini kontrol edebilirsin. Bu test ortamında gerçek ödeme alınmaz.</p>
              <DeliveryInfo
                heading="Kargo ve iade"
                cartMerchandiseAfterDiscount={quote && !cart?.pricingError ? Math.max(0, quote.merchandiseGross - quote.discount) : undefined}
              />
            </aside>
          </div>
        )}
      </main>
    </>
  );
}
