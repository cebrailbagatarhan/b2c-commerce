export const ADMIN_SESSION_EXPIRED = "29harf:admin-session-expired";

export type Staff = {
  id: number;
  email: string;
  roles: string[];
  displayName?: string | null;
  mustChangePassword?: boolean;
  twoFactorEnabled?: boolean;
  /** The role requires a second factor and none is set up yet: only the enrolment screen works. */
  twoFactorEnrolmentRequired?: boolean;
};

/** First sign-in step answer when a second factor is due (no session cookie is set yet). */
export type StaffTwoFactorChallenge = { twoFactorRequired: true; challenge: string };
export type StaffTwoFactorStatus = {
  available: boolean;
  enabled: boolean;
  pendingEnrolment: boolean;
  required: boolean;
  recoveryCodesRemaining: number;
  enabledAt: string | null;
};
export type StaffTwoFactorEnrolment = { secret: string; otpauthUri: string; issuer: string; account: string };
export type StaffRecoveryCodes = { recoveryCodes: string[] };

export type StaffRole = "ADMIN" | "MANAGEMENT" | "SUPPORT" | "WAREHOUSE" | "CONTENT";
export type StaffMember = {
  id: number;
  email: string;
  displayName: string | null;
  status: "ACTIVE" | "DISABLED";
  roles: StaffRole[];
  mustChangePassword: boolean;
  twoFactorEnabled?: boolean;
  twoFactorRequired?: boolean;
  version: number;
  createdAt: string;
  updatedAt: string;
  /** Set when the action was turned into a pending approval instead of being executed. */
  pendingApprovalKey?: string | null;
};
export type StaffPage = { items: StaffMember[]; page: number; size: number; total: number };
export type StaffResetResult = { staff: StaffMember; temporaryPassword: string | null };
export type AuditEvent = {
  id: number;
  actorId: number | null;
  actorEmail: string | null;
  action: string;
  targetType: string | null;
  targetKey: string | null;
  metadata: Record<string, unknown>;
  createdAt: string;
};
export type AuditPage = { items: AuditEvent[]; page: number; size: number; total: number };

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

export type AdminProduct = {
  id: number;
  sourceKind: "ERP" | "ADMIN";
  erpProductId: string;
  slug: string;
  name: string;
  description: string | null;
  active: boolean;
  publicationStatus: "DRAFT" | "PUBLISHED" | "ARCHIVED";
  publishedAt: string | null;
  brandName: string | null;
  categorySlug: string | null;
  categoryName: string | null;
  skuCode: string | null;
  barcode: string | null;
  publicPrice: number | null;
  stockQuantity: number | null;
  vatRate: number | null;
  imageCount: number;
  videoCount: number;
  updatedAt: string;
  skuCount: number;
  qualityIssues: string[];
  /** SKU the legacy product form edits and its optimistic version (sent back as skuVersion). */
  primarySkuId?: number | null;
  primarySkuVersion?: number | null;
  saleUnit?: string | null;
  packageQuantity?: number | null;
};

export type AdminProductPage = { items: AdminProduct[]; total: number; page: number; size: number };
export type AdminProductCode = { id: number; skuCode: string; barcode: string | null; active: boolean; stockQuantity: number };

export type AdminCategory = {
  id: number;
  slug: string;
  name: string;
};

export type AdminMedia = {
  id: number;
  productId: number;
  kind: "IMAGE" | "VIDEO";
  originalFilename: string | null;
  contentType: string;
  originalByteSize: number;
  byteSize: number;
  width: number;
  height: number;
  durationMs: number | null;
  altText: string | null;
  sortOrder: number;
  optimized: boolean;
  url: string;
  createdAt: string;
};

export type CatalogSyncRun = {
  id: number;
  source: string;
  mode: string;
  status: string;
  watermark: string | null;
  seenCount: number;
  createdCount: number;
  updatedCount: number;
  unchangedCount: number;
  staleCount: number;
  failedCount: number;
  startedAt: string;
  finishedAt: string | null;
  errorMessage: string | null;
};

export type CatalogSyncStatus = {
  source: string;
  configured: boolean;
  note: string;
  recentRuns: CatalogSyncRun[];
};

export type Campaign = {
  id: number;
  name: string;
  slug: string;
  status: "DRAFT" | "ACTIVE" | "PAUSED" | "ENDED";
  bannerText: string | null;
  targetScope: "ALL" | "CATEGORY" | "PRODUCT";
  targetKey: string | null;
  startsAt: string;
  endsAt: string;
  couponCode: string | null;
  discountType: "PERCENT" | "FIXED" | null;
  discountValue: number | null;
  maxUses: number | null;
  usedCount: number;
  couponActive: boolean | null;
  createdAt: string;
  updatedAt: string;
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
    if (response.status === 401 && typeof window !== "undefined") window.dispatchEvent(new Event(ADMIN_SESSION_EXPIRED));
    let message = `İstek başarısız: ${response.status}`;
    try {
      const payload = await response.json() as { error?: string; message?: string };
      if (payload.error) message = payload.error;
      else if (payload.message) message = payload.message;
    } catch {}
    const error = new Error(message) as Error & { status?: number };
    error.status = response.status;
    throw error;
  }
  if (response.status === 204) return undefined as T;
  return await response.json() as T;
}

export async function adminGet<T>(path: string, signal?: AbortSignal): Promise<T> {
  return decode<T>(await fetch(`/api/admin/${path}`, {
    signal,
    credentials: "include",
    cache: "no-store",
  }));
}

export async function adminRequest<T>(
  path: string,
  method: "POST" | "PUT" | "PATCH" | "DELETE",
  body?: unknown,
): Promise<T> {
  const token = await csrf();
  return decode<T>(await fetch(`/api/admin/${path}`, {
    method,
    credentials: "include",
    headers: {
      "X-CSRF-Token": token,
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  }));
}

export async function adminMutation<T>(path: string, body?: unknown): Promise<T> {
  return adminRequest<T>(path, "POST", body);
}

export async function adminUpload<T>(
  path: string,
  file: File,
  fields: Record<string, string | number>,
): Promise<T> {
  const token = await csrf();
  const data = new FormData();
  data.append("file", file);
  Object.entries(fields).forEach(([key, value]) => data.append(key, String(value)));

  return decode<T>(await fetch(`/api/admin/${path}`, {
    method: "POST",
    credentials: "include",
    headers: { "X-CSRF-Token": token },
    body: data,
  }));
}

export type InvoiceOverview = {
  providerConfigured: boolean; issuanceEnabled: boolean; message: string;
  items: { orderKey: string; grandTotal: number; currency: string; paidAt: string | null;
    billingType: string | null; companyName: string | null; status: string; preparedAt: string | null;
    documentStatus?: string | null; documentNumber?: string | null; ettn?: string | null;
    errorClass?: string | null; errorCode?: string | null; attempts?: number | null;
    nextAttemptAt?: string | null; issuedAt?: string | null; triggerSource?: string | null }[];
};

export type InvoiceCreditRow = {
  kind: "RETURN" | "CANCEL"; orderKey: string; reference: string; amount: number; currency: string;
  createdAt?: string | null; documentKey?: string | null; documentStatus?: string | null;
  documentNumber?: string | null; ettn?: string | null; originalDocumentNumber?: string | null;
  errorClass?: string | null; errorCode?: string | null; attempts?: number | null;
  nextAttemptAt?: string | null; issuedAt?: string | null; triggerSource?: string | null;
  canIssue: boolean; blockedReason?: string | null;
};

export type InvoiceCreditOverview = {
  providerConfigured: boolean; issuanceEnabled: boolean; autoIssue: boolean; message: string;
  items: InvoiceCreditRow[];
};
