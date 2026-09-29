"use client";

import { useState } from "react";
import { Button } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { CompareButton } from "@/app/components/comparison-selection";
import { FavoriteButton } from "@/app/components/favorite-button";

export function ProductPurchasePanel({ product }: { product: DemoProduct }) {
  const { addItem, busy, error } = useCart();
  const [added, setAdded] = useState(false);
  const [localError, setLocalError] = useState("");
  const price = formatDemoPrice(product.priceMinor);
  const apiMode = product.source === "api";
  const inStock = (product.stockQuantity ?? 0) >= 1;
  const cartReady = apiMode && Boolean(product.skuCode) && inStock;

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
          <span>{apiMode ? "Güncel tutar ve kargo bedeli sepetinizde gösterilir." : "Fixture önizlemesidir; satışa açık değildir."}</span>
        </div>
        <div className="product-buy__status">
          <span>{apiMode ? inStock ? "Stokta" : "Stokta yok" : "Demo ürün"}</span>
          <p>{apiMode ? "Ürünün fiyat ve stok durumu sepete eklenirken kontrol edilir." : "Bu görsel önizlemede sepete ekleme kapalıdır."}</p>
        </div>
        <Button size="lg" onClick={() => void handleAdd()} disabled={!cartReady || busy}>
          {busy ? "Ekleniyor…" : added ? "Sepete eklendi" : cartReady ? "Sepete ekle" : apiMode && !inStock ? "Stokta yok" : "Sepet kullanılamıyor"}
        </Button>
        <div className="product-buy__cart-status" aria-live="polite">
          {added && <><span>Ürün sepetine eklendi.</span><a href="/sepet">Sepete git →</a></>}
          {(localError || error) && <span>{localError || error}</span>}
        </div>
        <FavoriteButton slug={product.slug} />
        <CompareButton product={product} />
        <div className="product-buy__info">
          <div><strong>Sepet</strong><span>Giriş yapmadan da sepetini hazırlayabilirsin</span></div>
          <div><strong>Fiyat</strong><span>Kargo dahil toplamı sepetinde görebilirsin</span></div>
          <div><strong>Ödeme</strong><span>Bu test ortamında gerçek ödeme alınmaz</span></div>
        </div>
      </aside>
      <div className="mobile-buybar">
        <div><small>{apiMode ? "Katalog fiyatı" : "Demo fiyat"}</small><strong>{price}</strong></div>
        <Button onClick={() => void handleAdd()} disabled={!cartReady || busy}>
          {busy ? "Ekleniyor…" : added ? "Eklendi" : cartReady ? "Sepete ekle" : apiMode && !inStock ? "Stokta yok" : "Kapalı"}
        </Button>
      </div>
    </>
  );
}
