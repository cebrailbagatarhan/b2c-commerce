"use client";

import { useState } from "react";
import { Button } from "@29harf/ui";
import { useTestCart } from "@/app/cart/test-cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { FavoriteButton } from "@/app/components/favorite-button";

export function ProductPurchasePanel({ product }: { product: DemoProduct }) {
  const { addItem } = useTestCart();
  const [added, setAdded] = useState(false);
  const price = formatDemoPrice(product.priceMinor);
  const apiMode = product.source === "api";

  function handleAdd() {
    addItem(product);
    setAdded(true);
    window.setTimeout(() => setAdded(false), 1800);
  }

  return (
    <>
      <aside className="product-buy">
        <span className="product-buy__brand">{product.brand}</span>
        <h1>{product.name}</h1>
        <p>{product.shortDescription}</p>
        <div className="product-buy__price">
          <small>{apiMode ? "Katalog fiyatı" : "Demo fiyat"}</small>
          <strong>{price}</strong>
          <span>{apiMode ? "PostgreSQL catalog projection · KDV semantiği N06/N10 ile kesinleşecek" : "KDV dahil gösterim · gerçek satış fiyatı değildir"}</span>
        </div>
        <div className="product-buy__status">
          <span>{apiMode ? "Backend katalog ürünü" : "Demo ürün"}</span>
          <p>{apiMode ? "Ürün Spring Boot public katalog API'sinden geliyor; gerçek Netsis EXT kabulü N06 bekliyor." : "Gerçek stok ve teslimat verisi sonraki aşamalarda bağlanacak."}</p>
        </div>
        <Button size="lg" onClick={handleAdd}>{added ? "Sepete eklendi" : "Sepete ekle"}</Button>
        <div className="product-buy__cart-status" aria-live="polite">
          {added && <><span>Ürün test sepetine eklendi.</span><a href="/sepet">Sepete git →</a></>}
        </div>
        <FavoriteButton slug={product.slug} />
        <div className="product-buy__info">
          <div><strong>Sepet</strong><span>Tarayıcıda kalıcı test sepeti</span></div>
          <div><strong>Ödeme</strong><span>N14 aşamasında aktif olacak</span></div>
          <div><strong>Teslimat</strong><span>Gerçek kargo kuralı bağlı değil</span></div>
        </div>
      </aside>
      <div className="mobile-buybar">
        <div><small>{apiMode ? "Katalog fiyatı" : "Demo fiyat"}</small><strong>{price}</strong></div>
        <Button onClick={handleAdd}>{added ? "Eklendi" : "Sepete ekle"}</Button>
      </div>
    </>
  );
}
