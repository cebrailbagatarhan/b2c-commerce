/** Browser-side autocomplete source. Goes through the same-origin BFF proxy; failures are silent. */
export async function fetchSearchSuggestions(query: string, signal: AbortSignal): Promise<string[]> {
  const response = await fetch(`/api/v1/search/suggest?q=${encodeURIComponent(query)}&limit=6`, {
    signal,
    cache: "no-store",
    headers: { Accept: "application/json" },
  });
  if (!response.ok) return [];
  const payload: unknown = await response.json();
  return Array.isArray(payload) ? payload.filter((item): item is string => typeof item === "string") : [];
}
