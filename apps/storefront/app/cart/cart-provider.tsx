"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type PropsWithChildren,
} from "react";
import type { DemoProduct } from "@/lib/demo-catalog";
import {
  cartGet,
  cartMutation,
  type ServerCart,
} from "@/lib/cart-client";

type CartContextValue = {
  cart: ServerCart | null;
  itemCount: number;
  hydrated: boolean;
  busy: boolean;
  error: string;
  refresh: () => Promise<void>;
  addItem: (product: DemoProduct) => Promise<void>;
  setQuantity: (skuCode: string, quantity: number) => Promise<void>;
  removeItem: (skuCode: string) => Promise<void>;
  clear: () => Promise<void>;
};

const CartContext = createContext<CartContextValue | null>(null);

export function CartProvider({ children }: PropsWithChildren) {
  const [cart, setCart] = useState<ServerCart | null>(null);
  const [hydrated, setHydrated] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const refresh = useCallback(async () => {
    try {
      setError("");
      setCart(await cartGet());
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : "Sepet yüklenemedi.");
    } finally {
      setHydrated(true);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const run = useCallback(async (operation: () => Promise<ServerCart>) => {
    setBusy(true);
    setError("");
    try {
      setCart(await operation());
    } catch (requestError) {
      const message = requestError instanceof Error ? requestError.message : "Sepet işlemi başarısız.";
      setError(message);
      throw requestError;
    } finally {
      setBusy(false);
      setHydrated(true);
    }
  }, []);

  const addItem = useCallback(async (product: DemoProduct) => {
    if (!product.skuCode) throw new Error("Bu ürün için satış SKU'su hazır değil.");
    await run(() => cartMutation("/items", "POST", {
      skuCode: product.skuCode,
      quantity: 1,
    }));
  }, [run]);

  const setQuantity = useCallback(async (skuCode: string, quantity: number) => {
    await run(() => cartMutation(`/items/${encodeURIComponent(skuCode)}`, "PUT", { quantity }));
  }, [run]);

  const removeItem = useCallback(async (skuCode: string) => {
    await run(() => cartMutation(`/items/${encodeURIComponent(skuCode)}`, "DELETE"));
  }, [run]);

  const clear = useCallback(async () => {
    await run(() => cartMutation("", "DELETE"));
  }, [run]);

  const value = useMemo(() => ({
    cart,
    itemCount: cart?.itemCount ?? 0,
    hydrated,
    busy,
    error,
    refresh,
    addItem,
    setQuantity,
    removeItem,
    clear,
  }), [cart, hydrated, busy, error, refresh, addItem, setQuantity, removeItem, clear]);

  return <CartContext.Provider value={value}>{children}</CartContext.Provider>;
}

export function useCart() {
  const value = useContext(CartContext);
  if (!value) throw new Error("useCart must be used inside CartProvider");
  return value;
}
