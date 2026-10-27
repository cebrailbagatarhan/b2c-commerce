/** Types and labels for the co-purchase shelf panel (/birlikte-alinanlar). */

export type RecommendationRun = {
  id: number;
  trigger: "SCHEDULED" | "MANUAL";
  status: "SUCCEEDED" | "FAILED";
  startedAt: string;
  finishedAt: string;
  minSupport: number;
  windowDays: number;
  ordersConsidered: number;
  pairsWritten: number;
  errorClass: string | null;
};

export type RecommendationOverview = {
  shelfEnabled: boolean;
  jobEnabled: boolean;
  minSupport: number;
  windowDays: number;
  pairCount: number;
  hiddenPairCount: number;
  lastRun: RecommendationRun | null;
};

export type RecommendationPair = {
  productId: number;
  slug: string;
  name: string;
  relatedProductId: number;
  relatedSlug: string;
  relatedName: string;
  supportOrders: number;
  supportAccounts: number;
  hidden: boolean;
};

export const runStatusLabels: Record<RecommendationRun["status"], string> = { SUCCEEDED: "Başarılı", FAILED: "Başarısız" };
export const runTriggerLabels: Record<RecommendationRun["trigger"], string> = { SCHEDULED: "Zamanlanmış", MANUAL: "Elle" };

export function runSummary(run: RecommendationRun | null): string {
  if (!run) return "Henüz hesaplama yapılmadı.";
  const base = `${runTriggerLabels[run.trigger]} · ${runStatusLabels[run.status]} · ${run.ordersConsidered} sipariş, ${run.pairsWritten} çift (eşik ${run.minSupport}, son ${run.windowDays} gün)`;
  return run.status === "FAILED" && run.errorClass ? `${base} · hata: ${run.errorClass}` : base;
}
