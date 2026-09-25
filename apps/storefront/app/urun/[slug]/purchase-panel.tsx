"use client";

import { useState } from "react";
import { Button } from "@29harf/ui";
import { useTestCart } from "@/app/cart/test-cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";

export function ProductPurchasePanel({ product }: { product: DemoProduct }) {
  const { addItem } = useTestCart();
  const [added, setAdded] = useState(false);
  const price = formatDemoPrice(product.priceMinor);

  function handleAdd() {
    addItem(product.id);
    setAdded(true);
    window.setTimeout(() => setAdded(false), 1800);
  }

  return (
    <>
      <aside className="product-buy">
        <span className="product-buy__brand">{product.brand}</span>
        <h1>{product.name}</h1>
        <p>{product.shortDescription}</p>
        <div className="product-buy__price"><small>Demo fiyat</small><strong>{price}</strong><span>KDV dahil gösterim · gerçek satış fiyatı değildir</span></div>
        <div className="product-buy__status"><span>Demo ürün</span><p>Gerçek stok ve teslimat verisi N07+ aşamasında bağlanacak.</p></div>
        <Button size="lg" onClick={handleAdd}>{added ? "Sepete eklendi" : "Sepete ekle"}</Button>
        <div className="product-buy__cart-status" aria-live="polite">
          {added && <><span>Ürün test sepetine eklendi.</span><a href="/sepet">Sepete git →</a></>}
        </div>
        <button className="product-buy__favorite" type="button">♡ Favorilere ekle</button>
        <div className="product-buy__info">
          <div><strong>Sepet</strong><span>Tarayıcıda kalıcı test sepeti</span></div>
          <div><strong>Ödeme</strong><span>N14 aşamasında aktif olacak</span></div>
          <div><strong>Teslimat</strong><span>Gerçek kargo kuralı bağlı değil</span></div>
        </div>
      </aside>
      <div className="mobile-buybar">
        <div><small>Demo fiyat</small><strong>{price}</strong></div>
        <Button onClick={handleAdd}>{added ? "Eklendi" : "Sepete ekle"}</Button>
      </div>
    </>
  );
}
