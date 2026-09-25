"use client";

import { Header } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";

export function StoreHeader() {
  const { itemCount } = useCart();
  return <Header cartCount={itemCount} />;
}
