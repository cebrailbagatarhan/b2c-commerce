"use client";

import { DiscoveryNavigation } from "./comparison-selection";
import { Header } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";
import { fetchSearchSuggestions } from "@/lib/search-suggest";

export function StoreHeader() {
  const { itemCount } = useCart();
  return <><Header cartCount={itemCount} suggestSearch={fetchSearchSuggestions} /><DiscoveryNavigation /></>;
}
