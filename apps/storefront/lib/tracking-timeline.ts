// Pure helpers for the customer-facing carrier tracking timeline. The entries come from the API's
// normalized carrier events; nothing here builds a tracking URL from a tracking number.

export type TrackingEntry = {
  packageKey: string;
  status: string;
  label: string;
  occurredAt: string;
  location: string | null;
};

/** Entries of one package, oldest first (ties keep arrival order); invalid dates sort last. */
export function entriesForPackage(entries: TrackingEntry[] | undefined, packageKey: string): TrackingEntry[] {
  const time = (entry: TrackingEntry) => {
    const value = Date.parse(entry.occurredAt);
    return Number.isNaN(value) ? Number.POSITIVE_INFINITY : value;
  };
  return (entries ?? [])
    .map((entry, index) => ({ entry, index }))
    .filter(({ entry }) => entry.packageKey === packageKey)
    .sort((a, b) => time(a.entry) - time(b.entry) || a.index - b.index)
    .map(({ entry }) => entry);
}

/** Only an https URL that the carrier supplied is ever linked; anything else is dropped. */
export function carrierUrl(url: string | null | undefined): string | null {
  if (!url) return null;
  try {
    return new URL(url).protocol === "https:" ? url : null;
  } catch {
    return null;
  }
}

/** Short Turkish text for the most recent state, or null when the carrier reported nothing yet. */
export function latestSummary(entries: TrackingEntry[]): string | null {
  const last = entries.at(-1);
  if (!last) return null;
  return last.location ? `${last.label} · ${last.location}` : last.label;
}
