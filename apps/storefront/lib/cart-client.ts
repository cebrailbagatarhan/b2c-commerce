import { csrfToken } from "@/lib/csrf";

export type CartQuoteLine = {
  skuCode: string;
  productSlug: string;
  productName: string;
  quantity: number;
  unitGross: number;
  vatRate: number;
  originalGross: number;
  discount: number;
  net: number;
  vat: number;
  gross: number;
  /** Part of `discount` given by an automatic promotion; the rest is the coupon share. */
  promotionDiscount?: number;
  promotionId?: number | null;
  promotionName?: string | null;
};

export type AppliedPromotion = {
  id: number;
  name: string;
  type: "PERCENT_OFF" | "THRESHOLD_FIXED" | "BUY_X_PAY_Y";
  discount: number;
  stackableWithCoupon: boolean;
};

export type CartQuote = {
  currency: "TRY";
  lines: CartQuoteLine[];
  merchandiseGross: number;
  discount: number;
  shippingGross: number;
  netTotal: number;
  vatTotal: number;
  grandTotal: number;
  couponCode: string | null;
  /** discount = promotionDiscount + couponDiscount. */
  promotionDiscount?: number;
  couponDiscount?: number;
  promotions?: AppliedPromotion[];
};

export type ServerCartLine = {
  skuCode: string;
  productSlug: string;
  productName: string;
  brand: string | null;
  quantity: number;
  observedUnitPrice: number;
  currentUnitPrice: number | null;
  availableStock: number | null;
  currency: "TRY";
  imageUrl: string | null;
  priceChanged: boolean;
  stockChanged: boolean;
  available: boolean;
  saleUnit?: string | null;
  packageQuantity?: number | null;
};

export type ServerCart = {
  ownerType: "GUEST" | "CUSTOMER";
  version: number;
  items: ServerCartLine[];
  itemCount: number;
  quote: CartQuote | null;
  hasChanges: boolean;
  pricingError: string | null;
  mergePending: boolean;
};


async function decode(response: Response): Promise<ServerCart> {
  if (!response.ok) {
    let message = "Sepet şu anda yüklenemiyor. Lütfen biraz sonra tekrar deneyin.";
    try {
      const payload = await response.json() as { error?: string };
      if (payload.error) message = payload.error;
    } catch {}
    throw new Error(message);
  }
  return await response.json() as ServerCart;
}

export async function cartGet(): Promise<ServerCart> {
  return decode(await fetch("/api/cart", {
    credentials: "include",
    cache: "no-store",
  }));
}

export async function cartMutation(
  path: string,
  method: "POST" | "PUT" | "DELETE",
  body?: unknown,
): Promise<ServerCart> {
  const token = await csrfToken();
  const response = await fetch(`/api/cart${path}`, {
    method,
    credentials: "include",
    cache: "no-store",
    headers: {
      "X-CSRF-Token": token,
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return decode(response);
}

export type ReorderOutcome = {
  skuCode: string;
  productName: string;
  requested: number;
  quantity: number;
  reason: "UNAVAILABLE" | "OUT_OF_STOCK" | "STOCK_LIMITED" | "LINE_LIMIT" | "CART_FULL" | null;
};

export type ReorderResult = {
  added: ReorderOutcome[];
  reduced: ReorderOutcome[];
  skipped: ReorderOutcome[];
  cart: ServerCart;
};

/** Adds a past order's SKUs to the current cart at current prices and stock (server decides). */
export async function reorderToCart(orderKey: string): Promise<ReorderResult> {
  const token = await csrfToken();
  const response = await fetch(`/api/cart/reorder/${encodeURIComponent(orderKey)}`, {
    method: "POST",
    credentials: "include",
    cache: "no-store",
    headers: { "X-CSRF-Token": token },
  });
  if (!response.ok) {
    let message = "Ürünler sepete eklenemedi. Lütfen biraz sonra tekrar dene.";
    if (response.status === 401) message = "Oturumun sona ermiş. Lütfen yeniden giriş yap.";
    else if (response.status === 404) message = "Sipariş bulunamadı.";
    else {
      try {
        const payload = await response.json() as { error?: string };
        if (payload.error) message = payload.error;
      } catch {}
    }
    throw new Error(message);
  }
  return await response.json() as ReorderResult;
}
