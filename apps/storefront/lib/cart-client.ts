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
};

export type ServerCart = {
  ownerType: "GUEST" | "CUSTOMER";
  version: number;
  items: ServerCartLine[];
  itemCount: number;
  quote: CartQuote | null;
  hasChanges: boolean;
  pricingError: string | null;
};

async function csrf() {
  const response = await fetch("/api/account/csrf", {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw new Error("Sepet güvenlik anahtarı alınamadı.");
  return (await response.json() as { token: string }).token;
}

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
  const token = await csrf();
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
