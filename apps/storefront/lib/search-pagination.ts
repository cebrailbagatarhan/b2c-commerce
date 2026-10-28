/** Build search pagination links without dropping active filters or query terms. */
export type SearchParams = {
  q?: string;
  category?: string;
  brand?: string;
  minPrice?: string;
  maxPrice?: string;
  attribute?: string;
  sort?: string;
  page?: string;
};

export function pageHref(params: SearchParams, page: number): string {
  const next = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value && key !== "page") next.set(key, value);
  });
  next.set("page", String(page));
  return `/arama?${next.toString()}`;
}

/** Omit redundant first/last links when the adjacent page is already an endpoint. */
export function paginationTargets(page: number, totalPages: number) {
  return {
    first: page > 1 ? 0 : null,
    previous: page > 0 ? page - 1 : null,
    next: page + 1 < totalPages ? page + 1 : null,
    last: page + 2 < totalPages ? totalPages - 1 : null,
  };
}
