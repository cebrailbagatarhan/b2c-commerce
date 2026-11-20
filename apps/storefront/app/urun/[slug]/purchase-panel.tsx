"use client";

import { useState, type ReactNode } from "react";
import { Button } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { CompareButton } from "@/app/components/comparison-selection";
import { FavoriteButton } from "@/app/components/favorite-button";
import { StockAlertButton } from "@/app/components/stock-alert-button";
import { PriceAlertButton } from "@/app/components/price-alert-button";
import { saleUnitLabel } from "@/lib/sale-unit";
import { buildVariantUrl, resolveInitialVariantSku } from "@/lib/variant-selection";

export function ProductPurchasePanel({
  product,
  initialSku,
  children,
}: {
  product: DemoProduct;
  initialSku?: string;
  children?: ReactNode;
}) {
  const { addItem, busy, error } = useCart();
  const [added, setAdded] = useState(false);
  const [localError, setLocalError] = useState("");
  const variants = product.variants ?? [];
  const [selectedSku, setSelectedSku] = useState(() => resolveInitialVariantSku(variants, product.skuCode, initialSku));
  const selected = variants.find(v => v.skuCode === selectedSku);
  const chosenProduct = selected ? { ...product, skuCode: selected.skuCode, priceMinor: selected.priceMinor, stockQuantity: selected.stockQuantity } : product;
  const price = formatDemoPrice(chosenProduct.priceMinor);
  const unitText = saleUnitLabel(selected?.saleUnit, selected?.packageQuantity);
  const apiMode = product.source === "api";
  const inStock = (chosenProduct.stockQuantity ?? 0) >= 1;
  const cartReady = apiMode && Boolean(chosenProduct.skuCode) && inStock;

  function handleVariantChange(nextSku: string) {
    setSelectedSku(nextSku);
    setAdded(false);
    setLocalError("");
    if (typeof window !== "undefined") {
      const nextUrl = buildVariantUrl(window.location.pathname, window.location.search, nextSku, variants.length);
      window.history.replaceState(null, "", nextUrl);
    }
  }

  async function handleAdd() {
    setLocalError("");
    try {
      await addItem(chosenProduct);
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
        {variants.length > 1 && <label className="product-variant-picker">Seçenek
          <select aria-label="Ürün seçeneği" value={selectedSku} disabled={busy} onChange={e => handleVariantChange(e.target.value)}>
            {variants.map(v => <option key={v.skuCode} value={v.skuCode}>{v.label}{saleUnitLabel(v.saleUnit, v.packageQuantity) ? ` · ${saleUnitLabel(v.saleUnit, v.packageQuantity)}` : ""} · {formatDemoPrice(v.priceMinor)}{v.stockQuantity < 1 ? " · Tükendi" : ""}</option>)}
          </select>
        </label>}
        <p className="product-selected-code" aria-live="polite">Ürün kodu: {chosenProduct.skuCode ?? product.slug}{selected?.barcode ? ` · Barkod: ${selected.barcode}` : ""}</p>
        {unitText && <p className="product-selected-unit">Satış birimi: <strong>{unitText}</strong></p>}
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
        {apiMode && !inStock && chosenProduct.skuCode && <StockAlertButton key={`stock-${chosenProduct.skuCode}`} slug={product.slug} skuCode={chosenProduct.skuCode} />}
        {apiMode && chosenProduct.skuCode && chosenProduct.priceMinor > 0 && <PriceAlertButton key={`price-${chosenProduct.skuCode}`} slug={product.slug} skuCode={chosenProduct.skuCode} currentPriceMinor={chosenProduct.priceMinor} />}
        <FavoriteButton slug={product.slug} />
        <CompareButton product={product} />
        <div className="product-buy__info">
          <div><strong>Sepet</strong><span>Giriş yapmadan da sepetini hazırlayabilirsin</span></div>
          <div><strong>Fiyat</strong><span>Kargo dahil toplamı sepetinde görebilirsin</span></div>
          <div><strong>Ödeme</strong><span>Bu test ortamında gerçek ödeme alınmaz</span></div>
        </div>
        {children}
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
