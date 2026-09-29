import type { CustomerAddress } from "@/lib/account-client";
import type { CartQuote } from "@/lib/cart-client";

export type CheckoutShippingOption = {
  code: string;
  label: string;
  feeGross: number | null;
  estimatedDeliveryText: string | null;
};

export type BillingProfile = {
  type: "INDIVIDUAL" | "BUSINESS";
  companyName: string | null;
  taxOffice: string | null;
  taxId: string | null;
};

export type CheckoutView = {
  billingProfile?: BillingProfile;
  step: "ADDRESS" | "DELIVERY" | "PAYMENT";
  shippingAddressId: number | null;
  billingAddressId: number | null;
  shippingMethod: string | null;
  couponCode: string | null;
  shippingOptions: CheckoutShippingOption[];
  quote: CartQuote | null;
  quoteChanged: boolean;
  previousQuotedGrandTotal: number | null;
  message: string | null;
  termsConfigured: boolean;
  termsVersion: string | null;
  termsAccepted: boolean;
  readyForPayment: boolean;
  paymentProviderReady: boolean;
  expiresAt: string;
};

async function csrf() {
  const response = await fetch("/api/account/csrf", {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw new Error("Checkout güvenlik anahtarı alınamadı.");
  return (await response.json() as { token: string }).token;
}

async function decode(response: Response): Promise<CheckoutView> {
  if (!response.ok) {
    let message = `Checkout isteği başarısız: ${response.status}`;
    try {
      const payload = await response.json() as { error?: string };
      if (payload.error) message = payload.error;
    } catch {}
    const error = new Error(message) as Error & { status?: number };
    error.status = response.status;
    throw error;
  }
  return await response.json() as CheckoutView;
}

export async function checkoutGet(): Promise<CheckoutView> {
  return decode(await fetch("/api/checkout", {
    credentials: "include",
    cache: "no-store",
  }));
}

export async function checkoutMutation(
  path: "addresses" | "delivery" | "terms",
  method: "PUT" | "POST",
  body: unknown,
): Promise<CheckoutView> {
  const token = await csrf();
  return decode(await fetch(`/api/checkout/${path}`, {
    method,
    credentials: "include",
    cache: "no-store",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-Token": token,
    },
    body: JSON.stringify(body),
  }));
}

export type CheckoutAddress = CustomerAddress;
