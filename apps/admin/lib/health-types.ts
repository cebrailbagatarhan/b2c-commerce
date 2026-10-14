export type CatalogHealthRule = {
  code: string; title: string; description: string; severity: "high" | "medium" | "low";
  count: number; publication: string; quality: string; href: string;
};
export type CatalogHealthReport = { computedAt: string; publishedProducts: number; totalIssues: number; rules: CatalogHealthRule[] };

export type HealthLevel = "ok" | "warning" | "critical";
export type SystemHealthCheck = {
  key: string; title: string; status: HealthLevel; metrics: Record<string, number>; message: string; href: string;
};
export type SystemHealthDeadItem = {
  kind: "durable-jobs" | "search-outbox" | "stock-alert-events" | "price-alert-events"; id: number; label: string;
  attempts: number; lastError: string | null; at: string | null;
};
export type SystemHealthReport = {
  overall: HealthLevel; computedAt: string; checks: SystemHealthCheck[]; deadItems: SystemHealthDeadItem[];
};
export type RequeueResult = { requeued: boolean; status: string };

export const healthLabels: Record<HealthLevel, string> = { ok: "Normal", warning: "Uyarı", critical: "Kritik" };
export const deadKindLabels: Record<SystemHealthDeadItem["kind"], string> = {
  "durable-jobs": "Kalıcı iş", "search-outbox": "Arama indeksi", "stock-alert-events": "Stok habercisi", "price-alert-events": "Fiyat alarmı",
};
