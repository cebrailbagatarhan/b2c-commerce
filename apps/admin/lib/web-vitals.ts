// Field web vitals view model (N20). Types mirror GET /api/v1/admin/analytics/web-vitals.
export type VitalMetric = "LCP" | "INP" | "CLS" | "TTFB" | "FCP";
export type VitalRating = "good" | "needs-improvement" | "poor";
export type VitalDevice = "mobile" | "desktop";

export type VitalThreshold = { metric: VitalMetric; unit: string; good: number; poor: number };
export type VitalRow = {
  route: string; metric: VitalMetric; device: VitalDevice; samples: number; p75: number | null; rating: VitalRating | null;
  good: number; needsImprovement: number; poor: number; lowSample: boolean;
};
export type VitalSummary = {
  window: "24h" | "7d"; from: string; generatedAt: string; minReliableSamples: number;
  thresholds: VitalThreshold[]; rows: VitalRow[];
};

export const metricOrder: VitalMetric[] = ["LCP", "INP", "CLS", "TTFB", "FCP"];
export const metricLabels: Record<VitalMetric, string> = {
  LCP: "LCP (en büyük içerik)", INP: "INP (etkileşim)", CLS: "CLS (kayma)", TTFB: "TTFB (sunucu yanıtı)", FCP: "FCP (ilk içerik)",
};
export const ratingLabels: Record<VitalRating, string> = { good: "İyi", "needs-improvement": "Orta", poor: "Zayıf" };
/** Reuses the health pill palette (ok / warning / critical) so colours stay contrast-checked. */
export const ratingClass: Record<VitalRating, string> = { good: "ok", "needs-improvement": "warning", poor: "critical" };
export const deviceLabels: Record<VitalDevice, string> = { mobile: "Mobil", desktop: "Masaüstü" };

const number = new Intl.NumberFormat("tr-TR", { maximumFractionDigits: 2 });
const cls = new Intl.NumberFormat("tr-TR", { minimumFractionDigits: 3, maximumFractionDigits: 3 });

/** CLS is unitless; time metrics show milliseconds below one second and seconds above. */
export function formatVital(metric: VitalMetric, value: number | null): string {
  if (value === null) return "—";
  if (metric === "CLS") return cls.format(value);
  return value >= 1000 ? `${number.format(value / 1000)} sn` : `${Math.round(value)} ms`;
}

export function thresholdText(threshold: VitalThreshold): { good: string; poor: string } {
  return {
    good: `≤ ${formatVital(threshold.metric, threshold.good)}`,
    poor: `> ${formatVital(threshold.metric, threshold.poor)}`,
  };
}

export type RouteGroup = { route: string; cells: Map<string, VitalRow> };

/** Groups rows by route; cell key is `${metric}:${device}`. Route order follows the first appearance (API sorts by route). */
export function groupByRoute(rows: VitalRow[]): RouteGroup[] {
  const groups = new Map<string, RouteGroup>();
  for (const row of rows) {
    const group = groups.get(row.route) ?? { route: row.route, cells: new Map<string, VitalRow>() };
    group.cells.set(`${row.metric}:${row.device}`, row);
    groups.set(row.route, group);
  }
  return [...groups.values()];
}

/** Worst rating among a group's rows, used to sort problem routes first. 0 good, 1 needs improvement, 2 poor. */
export function worstSeverity(group: RouteGroup): number {
  let worst = 0;
  for (const row of group.cells.values()) {
    if (row.lowSample || row.rating === null) continue;
    worst = Math.max(worst, row.rating === "poor" ? 2 : row.rating === "needs-improvement" ? 1 : 0);
  }
  return worst;
}

export function windowLabel(window: "24h" | "7d"): string {
  return window === "24h" ? "Son 24 saat" : "Son 7 gün";
}
