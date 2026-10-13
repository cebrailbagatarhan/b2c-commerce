import { csrfToken } from "@/lib/csrf";

export type PaymentConfig = { provider: string; enabled: boolean; demo: boolean };

export type StartedPayment = {
  orderKey: string;
  paymentAttemptKey: string;
  provider: string;
  redirectUrl: string;
  demo: boolean;
  expiresAt: string;
};

export type OrderPaymentView = {
  orderKey: string;
  status: "AWAITING_PAYMENT" | "PAID" | "EXPIRED" | "CANCELLED" | "PAYMENT_REVIEW";
  currency: string;
  grandTotal: number;
  reservationExpiresAt: string;
  paymentAttemptKey: string | null;
  paymentStatus: string | null;
};

type ApiError = Error & { status?: number };

async function decode<T>(response: Response): Promise<T> {
  if (!response.ok) {
    let message = `İstek başarısız: ${response.status}`;
    try {
      const payload = await response.json() as { error?: string };
      if (payload.error) message = payload.error;
    } catch {}
    const error = new Error(message) as ApiError;
    error.status = response.status;
    throw error;
  }
  return await response.json() as T;
}

async function post<T>(path: string, body?: unknown, extraHeaders: Record<string, string> = {}): Promise<T> {
  const token = await csrfToken();
  return decode<T>(await fetch(path, {
    method: "POST",
    credentials: "include",
    cache: "no-store",
    headers: { "Content-Type": "application/json", "X-CSRF-Token": token, ...extraHeaders },
    body: JSON.stringify(body ?? {}),
  }));
}

export async function paymentConfig(): Promise<PaymentConfig> {
  try {
    return await decode<PaymentConfig>(await fetch("/api/v1/payments/config", { cache: "no-store" }));
  } catch {
    return { provider: "disabled", enabled: false, demo: false };
  }
}

const IDEMPOTENCY_STORAGE_KEY = "29harf-order-idempotency";

/** The key survives reloads so a retried click never creates a second order. */
export function checkoutIdempotencyKey(): string {
  try {
    const existing = window.sessionStorage.getItem(IDEMPOTENCY_STORAGE_KEY);
    if (existing) return existing;
    const created = `web-${crypto.randomUUID()}`;
    window.sessionStorage.setItem(IDEMPOTENCY_STORAGE_KEY, created);
    return created;
  } catch {
    return `web-${crypto.randomUUID()}`;
  }
}

export function clearCheckoutIdempotencyKey() {
  try { window.sessionStorage.removeItem(IDEMPOTENCY_STORAGE_KEY); } catch {}
}

export async function prepareOrder(): Promise<OrderPaymentView> {
  return post<OrderPaymentView>("/api/v1/orders", {}, { "Idempotency-Key": checkoutIdempotencyKey() });
}

export async function startPayment(orderKey: string): Promise<StartedPayment> {
  return post<StartedPayment>(`/api/v1/orders/${encodeURIComponent(orderKey)}/payment`);
}

export async function demoOutcome(orderKey: string, outcome: "SUCCEEDED" | "FAILED" | "CANCELLED") {
  return post<{ outcome: string; duplicate: boolean }>(
    `/api/v1/orders/${encodeURIComponent(orderKey)}/payment/demo-outcome`,
    { outcome },
  );
}

export async function getOrder(orderKey: string): Promise<OrderPaymentView> {
  return decode<OrderPaymentView>(await fetch(`/api/v1/orders/${encodeURIComponent(orderKey)}`, {
    credentials: "include",
    cache: "no-store",
  }));
}

/** Only same-site paths or https provider URLs are followed. */
export function goToPayment(url: string) {
  if ((url.startsWith("/") && !url.startsWith("//")) || url.startsWith("https://")) {
    window.location.assign(url);
  }
}
