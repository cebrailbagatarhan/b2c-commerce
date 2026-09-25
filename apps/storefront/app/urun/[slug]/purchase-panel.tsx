"use client";

import { useState } from "react";
import { Button, Modal } from "@29harf/ui";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";

export function ProductPurchasePanel({ product }: { product: DemoProduct }) {
  const [open, setOpen] = useState(false);
  const price = formatDemoPrice(product.priceMinor);
  return (
    <>
      <aside className="product-buy">
        <span className="product-buy__brand">{product.brand}</span>
        <h1>{product.name}</h1>
        <p>{product.shortDescription}</p>
        <div className="product-buy__price"><small>Demo fiyat</small><strong>{price}</strong><span>KDV dahil gösterim · gerçek satış fiyatı değildir</span></div>
        <div className="product-buy__status"><span>Demo ürün</span><p>Gerçek stok ve teslimat verisi N07+ aşamasında bağlanacak.</p></div>
        <Button size="lg" onClick={() => setOpen(true)}>Sepete ekle</Button>
        <button className="product-buy__favorite" type="button">♡ Favorilere ekle</button>
        <div className="product-buy__info">
          <div><strong>Ürün bilgisi</strong><span>Sentetik test verisi</span></div>
          <div><strong>Ödeme</strong><span>N14 aşamasında aktif olacak</span></div>
          <div><strong>Teslimat</strong><span>Gerçek kargo kuralı bağlı değil</span></div>
        </div>
      </aside>

      <div className="mobile-buybar">
        <div><small>Demo fiyat</small><strong>{price}</strong></div>
        <Button onClick={() => setOpen(true)}>Sepete ekle</Button>
      </div>

      <Modal open={open} onClose={() => setOpen(false)} title="Sepet henüz demo aşamasında" description="Gerçek sepet ve fiyatlama N11'de backend kurallarıyla bağlanacak.">
        <p>Bu önizleme yalnız ürün detayındaki satın alma hiyerarşisini test eder; sipariş oluşturmaz.</p>
        <Button onClick={() => setOpen(false)}>Tamam</Button>
      </Modal>
    </>
  );
}
