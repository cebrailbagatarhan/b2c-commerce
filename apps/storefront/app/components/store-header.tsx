"use client";

import { Header } from "@29harf/ui";
import { useTestCart } from "@/app/cart/test-cart-provider";

export function StoreHeader() {
  const { itemCount } = useTestCart();
  return <Header cartCount={itemCount} />;
}
