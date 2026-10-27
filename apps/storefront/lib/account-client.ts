import { csrfToken } from "@/lib/csrf";

export type PublicAccount = {
  id: number;
  email: string;
  emailVerified: boolean;
  fullName: string | null;
  phone: string | null;
  version: number;
};

export type AccountSession = {
  id: number;
  createdAt: string;
  lastSeenAt: string;
  expiresAt: string;
  device: string | null;
  current: boolean;
};

export type CustomerAddress = {
  id: number;
  label: string;
  recipientName: string;
  phone: string;
  addressLine1: string;
  addressLine2: string | null;
  district: string;
  city: string;
  postalCode: string | null;
  countryCode: "TR";
  defaultShipping: boolean;
  defaultBilling: boolean;
};

export type FavoriteProduct = {
  slug: string;
  categorySlug: string;
  brand: string | null;
  name: string;
  description: string | null;
  publicPrice: number;
  currency: "TRY";
  imageUrl: string | null;
  imageAlt: string | null;
};

export type StockAlertItem = {
  skuCode: string;
  variantKey: string;
  productName: string;
  productSlug: string;
  createdAt: string;
};

export type OrderSummary = {
  orderKey: string;
  status: "AWAITING_PAYMENT" | "PAID" | "EXPIRED" | "CANCELLED" | "PAYMENT_REVIEW";
  fulfilmentStatus: "UNFULFILLED" | "PREPARING" | "SHIPPED" | "DELIVERED" | "CANCELLED";
  currency: "TRY";
  grandTotal: number;
  paidAt: string | null;
  createdAt: string;
  updatedAt: string;
};

export type OrderLine = {
  lineNo: number;
  skuCode: string;
  productSlug: string;
  productName: string;
  quantity: number;
  unitGross: number;
  vatRate: number;
  discount: number;
  vat: number;
  gross: number;
  /** Sale unit and package size at order time; null for orders placed before the unit was recorded. */
  saleUnit?: string | null;
  packageQuantity?: number | null;
};

export type OrderEvent = {
  eventType: string;
  actorType: "SYSTEM" | "CUSTOMER" | "STAFF" | "PROVIDER";
  message: string;
  metadataJson: string | null;
  createdAt: string;
};

export type OrderShipment = {
  id: number;
  packageKey: string;
  carrierName: string;
  trackingNumber: string | null;
  trackingUrl: string | null;
  status: "PREPARING" | "SHIPPED" | "DELIVERED" | "CANCELLED";
  shippedAt: string | null;
  deliveredAt: string | null;
  createdAt: string;
  updatedAt: string;
};

/** Normalized carrier event (only present when a carrier integration produced tracking data). */
export type OrderTrackingEntry = {
  packageKey: string;
  status: string;
  label: string;
  occurredAt: string;
  location: string | null;
};

/** Customer's own iade faturası / iptal belgesi; never carries internal references, numbers or errors. */
export type OrderCreditDocument = {
  documentKey: string;
  kind: "RETURN" | "CANCEL";
  title: string;
  status: "PREPARING" | "ISSUED";
  amount: number;
  currency: string;
  issuedAt: string | null;
  documentAvailable: boolean;
  message: string;
};

export type OrderDetail = {
  invoice?: { status: string; documentAvailable: boolean; message: string };
  creditDocuments?: OrderCreditDocument[];
  /** Neutral processing notice; never carries ERP references or errors. */
  processing?: { state: "RECEIVED" | "PROCESSING"; message: string } | null;
  order: OrderSummary;
  lines: OrderLine[];
  events: OrderEvent[];
  shipments: OrderShipment[];
  tracking?: OrderTrackingEntry[];
  cancellationAllowed: boolean;
};


export async function accountGet<T>(path: string): Promise<T> {
  const response = await fetch(`/api/account/${path}`, {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) {
    const error = new Error(`Account request failed: ${response.status}`) as Error & { status?: number };
    error.status = response.status;
    throw error;
  }
  return await response.json() as T;
}

export async function accountMutation<T>(
  path: string,
  method: "POST" | "PUT" | "DELETE",
  body?: unknown,
): Promise<T | null> {
  const token = await csrfToken();
  const response = await fetch(`/api/account/${path}`, {
    method,
    credentials: "include",
    headers: {
      "X-CSRF-Token": token,
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });

  if (!response.ok) {
    let message = `İstek başarısız: ${response.status}`;
    try {
      const payload = await response.json() as { error?: string };
      if (payload.error) message = payload.error;
    } catch {}
    const error = new Error(message) as Error & { status?: number };
    error.status = response.status;
    throw error;
  }

  if (response.status === 204) return null;
  return await response.json() as T;
}
