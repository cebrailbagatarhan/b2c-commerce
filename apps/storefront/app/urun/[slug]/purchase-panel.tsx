"use client";

import { useState } from "react";
import { Button } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { FavoriteButton } from "@/app/components/favorite-button";

export function ProductPurchasePanel({ product }: { product: DemoProduct }) {
  const { addItem, busy, error } = useCart();
  const [added, setAdded] = useState(false);
  const [localError, setLocalError] = useState("");
  const price = formatDemoPrice(product.priceMinor);
  const apiMode = product.source === "api";
  const cartReady = apiMode && Boolean(product.skuCode);

  async function handleAdd() {
    setLocalError("");
    try {
      await addItem(product);
      setAdded(true);
      window.setTimeout(() => setAdded(false), 1800);
    } catch (requestError) {
      setLocalError(requestError instanceof Error ? requestError.message : "Sepete eklenemedi.");
    }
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
          <span>{apiMode ? "Sunucu fiyatlaması sepet aşamasında stok ve KDV ile yeniden doğrulanır." : "Fixture önizlemesidir; satışa açık değildir."}</span>
        </div>
        <div className="product-buy__status">
          <span>{apiMode ? "Backend katalog ürünü" : "Demo ürün"}</span>
          <p>{apiMode ? "Sepet sunucuda kalıcıdır; fiyat ve stok değişiklikleri yeniden kontrol edilir." : "Sepete ekleme yalnız API katalog modunda aktiftir."}</p>
        </div>
        <Button size="lg" onClick={() => void handleAdd()} disabled={!cartReady || busy}>
          {busy ? "Ekleniyor…" : added ? "Sepete eklendi" : cartReady ? "Sepete ekle" : "Sepet kullanılamıyor"}
        </Button>
        <div className="product-buy__cart-status" aria-live="polite">
          {added && <><span>Ürün kalıcı sepete eklendi.</span><a href="/sepet">Sepete git →</a></>}
          {(localError || error) && <span>{localError || error}</span>}
        </div>
        <FavoriteButton slug={product.slug} />
        <div className="product-buy__info">
          <div><strong>Sepet</strong><span>Sunucuda kalıcı misafir/kullanıcı sepeti</span></div>
          <div><strong>Fiyat</strong><span>KDV ve kargo sunucuda yeniden hesaplanır</span></div>
          <div><strong>Ödeme</strong><span>Checkout N12/N14 ile açılacak</span></div>
        </div>
      </aside>
      <div className="mobile-buybar">
        <div><small>{apiMode ? "Katalog fiyatı" : "Demo fiyat"}</small><strong>{price}</strong></div>
        <Button onClick={() => void handleAdd()} disabled={!cartReady || busy}>
          {busy ? "Ekleniyor…" : added ? "Eklendi" : cartReady ? "Sepete ekle" : "Kapalı"}
        </Button>
      </div>
    </>
  );
}
