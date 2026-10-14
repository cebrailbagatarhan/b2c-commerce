/** Pure state helpers for the header search combobox (kept framework-free so node --test can run them). */

export const SUGGEST_MIN_CHARS = 2;
export const SUGGEST_DEBOUNCE_MS = 200;

export type ComboboxState = {
  open: boolean;
  /** Index of the highlighted option, or -1 when the text box itself has the focus. */
  active: number;
  count: number;
};

export type ComboboxAction =
  | { type: "results"; count: number }
  | { type: "close" }
  | { type: "reopen" }
  | { type: "next" }
  | { type: "prev" }
  | { type: "hover"; index: number };

export const initialComboboxState: ComboboxState = { open: false, active: -1, count: 0 };

export function normalizeQuery(value: string): string {
  return value.replace(/\s+/g, " ").trim();
}

export function shouldSuggest(value: string): boolean {
  return Array.from(normalizeQuery(value)).length >= SUGGEST_MIN_CHARS;
}

export function comboboxReducer(state: ComboboxState, action: ComboboxAction): ComboboxState {
  switch (action.type) {
    case "results":
      return { open: action.count > 0, active: -1, count: action.count };
    case "close":
      return { ...state, open: false, active: -1 };
    case "reopen":
      return state.count > 0 ? { ...state, open: true } : state;
    case "next": {
      if (state.count === 0) return state;
      if (!state.open) return { ...state, open: true, active: 0 };
      return { ...state, active: state.active + 1 >= state.count ? -1 : state.active + 1 };
    }
    case "prev": {
      if (state.count === 0) return state;
      if (!state.open) return { ...state, open: true, active: state.count - 1 };
      return { ...state, active: state.active <= -1 ? state.count - 1 : state.active - 1 };
    }
    case "hover":
      return action.index >= 0 && action.index < state.count ? { ...state, active: action.index } : state;
    default:
      return state;
  }
}

/** Keeps only distinct, non-empty string suggestions from an untrusted payload. */
export function cleanSuggestions(payload: unknown, limit = 6): string[] {
  if (!Array.isArray(payload)) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const entry of payload) {
    if (typeof entry !== "string") continue;
    const text = normalizeQuery(entry);
    if (!text || text.length > 120) continue;
    const key = text.toLocaleLowerCase("tr-TR");
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(text);
    if (out.length >= limit) break;
  }
  return out;
}

export function searchHref(query: string): string {
  return `/arama?q=${encodeURIComponent(normalizeQuery(query))}`;
}
