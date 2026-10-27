export type PromotionType = "PERCENT_OFF" | "THRESHOLD_FIXED" | "BUY_X_PAY_Y";
export type PromotionScope = "ALL" | "CATEGORY" | "BRAND" | "PRODUCT";

export type Promotion = {
  id: number;
  name: string;
  type: PromotionType;
  targetScope: PromotionScope;
  targetKeys: string[];
  percentOff: number | null;
  fixedOff: number | null;
  thresholdGross: number | null;
  buyQuantity: number | null;
  payQuantity: number | null;
  maxDiscount: number | null;
  startsAt: string;
  endsAt: string;
  active: boolean;
  priority: number;
  stackableWithCoupon: boolean;
  version: number;
  createdAt: string;
  updatedAt: string;
};
export type PromotionVersion = {
  version: number;
  changedAt: string;
  changedByStaffId: number | null;
  changedByEmail: string | null;
  snapshot: Record<string, unknown>;
};
export type PromotionDetail = { promotion: Promotion; versions: PromotionVersion[] };

export const typeLabels: Record<PromotionType, string> = {
  PERCENT_OFF: "Yüzde indirim",
  THRESHOLD_FIXED: "Sepet tutarına sabit indirim",
  BUY_X_PAY_Y: "X al Y öde",
};
export const scopeLabels: Record<PromotionScope, string> = {
  ALL: "Tüm sepet", CATEGORY: "Kategoriler", BRAND: "Markalar", PRODUCT: "Ürünler",
};

/** Europe/Istanbul has no daylight saving time since 2016: the offset is always +03:00. */
export const ISTANBUL_OFFSET = "+03:00";

/** "2026-10-15T09:30" (Istanbul wall clock, as typed in a datetime-local input) -> ISO with offset. */
export function istanbulLocalToIso(local: string): string {
  return `${local.length === 16 ? `${local}:00` : local}${ISTANBUL_OFFSET}`;
}

/** Instant -> "YYYY-MM-DDTHH:mm" in Europe/Istanbul for a datetime-local input. */
export function isoToIstanbulLocal(iso: string): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Istanbul", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hourCycle: "h23",
  }).formatToParts(new Date(iso));
  const get = (type: string) => parts.find((part) => part.type === type)?.value ?? "00";
  return `${get("year")}-${get("month")}-${get("day")}T${get("hour")}:${get("minute")}`;
}

export function istanbulDisplay(iso: string): string {
  return new Intl.DateTimeFormat("tr-TR", { timeZone: "Europe/Istanbul", dateStyle: "medium", timeStyle: "short" }).format(new Date(iso));
}

export type PromotionStatus = "ACTIVE" | "SCHEDULED" | "ENDED" | "PASSIVE";
export function promotionStatus(promotion: Pick<Promotion, "active" | "startsAt" | "endsAt">, now = Date.now()): PromotionStatus {
  if (!promotion.active) return "PASSIVE";
  if (Date.parse(promotion.startsAt) > now) return "SCHEDULED";
  if (Date.parse(promotion.endsAt) <= now) return "ENDED";
  return "ACTIVE";
}
export const statusLabels: Record<PromotionStatus, string> = {
  ACTIVE: "Şu an geçerli", SCHEDULED: "Planlandı", ENDED: "Süresi doldu", PASSIVE: "Pasif",
};

/** Human summary of the rule, used in the list. */
export function ruleSummary(promotion: Promotion, money: (value: number) => string): string {
  const targets = promotion.targetScope === "ALL" ? "tüm sepet" : `${scopeLabels[promotion.targetScope].toLocaleLowerCase("tr-TR")}: ${promotion.targetKeys.join(", ")}`;
  const cap = promotion.maxDiscount !== null ? `; sipariş başına en fazla ${money(promotion.maxDiscount)}` : "";
  switch (promotion.type) {
    case "PERCENT_OFF": return `%${promotion.percentOff} indirim — ${targets}${cap}`;
    case "THRESHOLD_FIXED": return `${money(promotion.thresholdGross ?? 0)} ve üzeri sepette ${money(promotion.fixedOff ?? 0)} indirim — ${targets}${cap}`;
    case "BUY_X_PAY_Y": return `${promotion.buyQuantity} al ${promotion.payQuantity} öde — ${targets}${cap}`;
  }
}

/** A picked target. `name` is only for display; the server receives the slug and validates that it exists. */
export type PromotionTarget = { slug: string; name: string };
/** Same limit as the server (AdminPromotionService.MAX_TARGETS). */
export const MAX_TARGETS = 50;

export type PromotionDraft = {
  id: number | null;
  version: number | null;
  name: string;
  type: PromotionType;
  targetScope: PromotionScope;
  targets: PromotionTarget[];
  percentOff: string;
  fixedOff: string;
  thresholdGross: string;
  buyQuantity: string;
  payQuantity: string;
  maxDiscount: string;
  startsAt: string;
  endsAt: string;
  active: boolean;
  priority: string;
  stackableWithCoupon: boolean;
};

export function emptyDraft(now = new Date()): PromotionDraft {
  const start = isoToIstanbulLocal(now.toISOString());
  const end = isoToIstanbulLocal(new Date(now.getTime() + 7 * 86_400_000).toISOString());
  return {
    id: null, version: null, name: "", type: "PERCENT_OFF", targetScope: "CATEGORY", targets: [], percentOff: "",
    fixedOff: "", thresholdGross: "", buyQuantity: "3", payQuantity: "2", maxDiscount: "", startsAt: start, endsAt: end,
    active: true, priority: "100", stackableWithCoupon: false,
  };
}

export function draftFrom(promotion: Promotion): PromotionDraft {
  return {
    id: promotion.id, version: promotion.version, name: promotion.name, type: promotion.type, targetScope: promotion.targetScope,
    targets: promotion.targetKeys.map((slug) => ({ slug, name: slug })), percentOff: promotion.percentOff?.toString() ?? "",
    fixedOff: promotion.fixedOff?.toString() ?? "", thresholdGross: promotion.thresholdGross?.toString() ?? "",
    buyQuantity: promotion.buyQuantity?.toString() ?? "3", payQuantity: promotion.payQuantity?.toString() ?? "2",
    maxDiscount: promotion.maxDiscount?.toString() ?? "", startsAt: isoToIstanbulLocal(promotion.startsAt),
    endsAt: isoToIstanbulLocal(promotion.endsAt), active: promotion.active, priority: String(promotion.priority),
    stackableWithCoupon: promotion.stackableWithCoupon,
  };
}

const decimal = (value: string) => (value.trim() === "" ? null : Number(value.replace(",", ".")));

/** Request body for the API; the server re-validates everything. */
export function toInput(draft: PromotionDraft) {
  const keys = [...new Set(draft.targets.map((target) => target.slug.trim()).filter(Boolean))];
  return {
    name: draft.name.trim(),
    type: draft.type,
    targetScope: draft.targetScope,
    targetKeys: draft.targetScope === "ALL" ? [] : keys,
    percentOff: draft.type === "PERCENT_OFF" ? decimal(draft.percentOff) : null,
    fixedOff: draft.type === "THRESHOLD_FIXED" ? decimal(draft.fixedOff) : null,
    thresholdGross: draft.type === "THRESHOLD_FIXED" ? decimal(draft.thresholdGross) : null,
    buyQuantity: draft.type === "BUY_X_PAY_Y" ? Number(draft.buyQuantity) : null,
    payQuantity: draft.type === "BUY_X_PAY_Y" ? Number(draft.payQuantity) : null,
    maxDiscount: decimal(draft.maxDiscount),
    startsAt: istanbulLocalToIso(draft.startsAt),
    endsAt: istanbulLocalToIso(draft.endsAt),
    active: draft.active,
    priority: Number(draft.priority),
    stackableWithCoupon: draft.stackableWithCoupon,
    version: draft.version,
  };
}

/** Adds a target once (by slug); returns the same list when it is a duplicate or the limit is reached. */
export function addTarget(targets: PromotionTarget[], target: PromotionTarget): PromotionTarget[] {
  if (targets.length >= MAX_TARGETS || targets.some((item) => item.slug === target.slug)) return targets;
  return [...targets, target];
}

export function removeTarget(targets: PromotionTarget[], slug: string): PromotionTarget[] {
  return targets.filter((item) => item.slug !== slug);
}

/** Turkish-aware, accent-tolerant contains-match used by the client-side category filter. */
export function matchesQuery(text: string, query: string): boolean {
  const fold = (value: string) => value.toLocaleLowerCase("tr-TR").normalize("NFD").replace(/\p{Diacritic}/gu, "").replace(/ı/g, "i");
  return fold(text).includes(fold(query.trim()));
}

/** Changing the target kind makes the old slugs meaningless (a category slug is not a brand), so they are dropped. */
export function withScope(draft: PromotionDraft, targetScope: PromotionScope): PromotionDraft {
  return draft.targetScope === targetScope ? draft : { ...draft, targetScope, targets: [] };
}
