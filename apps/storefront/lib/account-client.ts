export type PublicAccount = {
  id: number;
  email: string;
  emailVerified: boolean;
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

async function csrf() {
  const response = await fetch("/api/account/csrf", {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw new Error("CSRF token alınamadı.");
  return (await response.json() as { token: string }).token;
}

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
  const token = await csrf();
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
