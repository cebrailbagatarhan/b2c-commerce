"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState, type PropsWithChildren } from "react";
import type { DemoProduct } from "@/lib/demo-catalog";

export type TestCartLine = {
  productId: string;
  quantity: number;
  product: DemoProduct;
};

type CartContextValue = {
  items: TestCartLine[];
  itemCount: number;
  hydrated: boolean;
  addItem: (product: DemoProduct) => void;
  setQuantity: (productId: string, quantity: number) => void;
  removeItem: (productId: string) => void;
  clear: () => void;
};

const STORAGE_KEY = "29harf:test-cart:v2";
const CartContext = createContext<CartContextValue | null>(null);

function sanitize(value: unknown): TestCartLine[] {
  if (!Array.isArray(value)) return [];
  return value.flatMap((line) => {
    if (!line || typeof line !== "object") return [];
    const productId = "productId" in line && typeof line.productId === "string" ? line.productId : "";
    const quantity = "quantity" in line && typeof line.quantity === "number" ? Math.max(1, Math.min(20, Math.trunc(line.quantity))) : 0;
    const product = "product" in line && line.product && typeof line.product === "object" ? line.product as DemoProduct : null;
    return productId && quantity && product ? [{ productId, quantity, product }] : [];
  });
}

export function TestCartProvider({ children }: PropsWithChildren) {
  const [items, setItems] = useState<TestCartLine[]>([]);
  const [hydrated, setHydrated] = useState(false);

  useEffect(() => {
    try {
      const raw = window.localStorage.getItem(STORAGE_KEY);
      if (raw) setItems(sanitize(JSON.parse(raw)));
    } catch {
      window.localStorage.removeItem(STORAGE_KEY);
    } finally {
      setHydrated(true);
    }
  }, []);

  useEffect(() => {
    if (hydrated) window.localStorage.setItem(STORAGE_KEY, JSON.stringify(items));
  }, [items, hydrated]);

  const addItem = useCallback((product: DemoProduct) => {
    setItems((current) => {
      const existing = current.find((line) => line.productId === product.id);
      return existing
        ? current.map((line) => line.productId === product.id ? { ...line, product, quantity: Math.min(20, line.quantity + 1) } : line)
        : [...current, { productId: product.id, quantity: 1, product }];
    });
  }, []);

  const setQuantity = useCallback((productId: string, quantity: number) => {
    const safe = Math.max(0, Math.min(20, Math.trunc(quantity)));
    setItems((current) => safe === 0
      ? current.filter((line) => line.productId !== productId)
      : current.map((line) => line.productId === productId ? { ...line, quantity: safe } : line));
  }, []);

  const removeItem = useCallback((productId: string) => setItems((current) => current.filter((line) => line.productId !== productId)), []);
  const clear = useCallback(() => setItems([]), []);

  const value = useMemo(() => ({
    items,
    itemCount: items.reduce((sum, line) => sum + line.quantity, 0),
    hydrated,
    addItem,
    setQuantity,
    removeItem,
    clear,
  }), [items, hydrated, addItem, setQuantity, removeItem, clear]);

  return <CartContext.Provider value={value}>{children}</CartContext.Provider>;
}

export function useTestCart() {
  const value = useContext(CartContext);
  if (!value) throw new Error("useTestCart must be used inside TestCartProvider");
  return value;
}
