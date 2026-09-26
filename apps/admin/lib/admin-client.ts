export type Staff = {
  id: number;
  email: string;
  roles: string[];
};

export type Overview = {
  membersTotal: number;
  membersVerified: number;
  activeMembers7d: number;
  logins7d: number;
  paidOrders7d: number;
  revenue7d: number;
  paidOrders30d: number;
  revenue30d: number;
};

export type Member = {
  accountId: number;
  email: string;
  status: string;
  emailVerifiedAt: string | null;
  createdAt: string;
  lastLoginAt: string | null;
  failedLogin30d: number;
  paidOrders: number;
  paidRevenue: number;
};

export type AccessEvent = {
  eventType: string;
  createdAt: string;
};

export type OrderOps = {
  orderKey: string;
  accountId: number;
  email: string;
  status: string;
  fulfilmentStatus: string;
  currency: string;
  grandTotal: number;
  paidAt: string | null;
  createdAt: string;
};

export type MemberDetail = {
  member: Member;
  accessEvents: AccessEvent[];
  orders: OrderOps[];
};

export type NotificationRow = {
  id: number;
  eventKey: string;
  accountId: number | null;
  recipientEmail: string;
  templateKey: string;
  status: string;
  attempts: number;
  availableAt: string;
  sentAt: string | null;
  lastError: string | null;
  createdAt: string;
};

export type SalesForecast = {
  dataQuality: string;
  method: string;
  sampleDays: number;
  paidOrdersInSample: number;
  actualRevenue7d: number;
  actualRevenueSample: number;
  forecastRevenue7d: number | null;
  forecastRevenue30d: number | null;
  forecastOrders7d: number | null;
  note: string;
};

export type DemandForecast = {
  skuCode: string;
  productName: string;
  dataQuality: string;
  sampleDays: number;
  units7d: number;
  units30d: number;
  stockQuantity: number;
  forecastUnits7d: number | null;
  expectedDailyUnits: number | null;
  stockCoverDays: number | null;
  stockRisk: string;
};

async function csrf() {
  const response = await fetch("/api/csrf", {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw new Error("CSRF anahtarı alınamadı.");
  return (await response.json() as { token: string }).token;
}

async function decode<T>(response: Response): Promise<T> {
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
  if (response.status === 204) return undefined as T;
  return await response.json() as T;
}

export async function adminGet<T>(path: string): Promise<T> {
  return decode<T>(await fetch(`/api/admin/${path}`, {
    credentials: "include",
    cache: "no-store",
  }));
}

export async function adminMutation<T>(
  path: string,
  body?: unknown,
): Promise<T> {
  const token = await csrf();
  return decode<T>(await fetch(`/api/admin/${path}`, {
    method: "POST",
    credentials: "include",
    headers: {
      "X-CSRF-Token": token,
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  }));
}
