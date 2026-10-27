import type { ReviewStatus } from "@/lib/product-review-rules";

export type ReviewReply = { author: string; body: string; repliedAt: string };
export type ReviewSummary = { count: number; average: number | null; distribution: Record<string, number> };
export type PublicReview = {
  key: string;
  reviewerDisplay: string;
  rating: number;
  title: string | null;
  body: string | null;
  reviewedAt: string;
  reply: ReviewReply | null;
};
export type PublicReviewPage = {
  summary: ReviewSummary;
  items: PublicReview[];
  page: number;
  size: number;
  totalItems: number;
  hasMore: boolean;
};
export type MyReview = {
  key: string;
  productSlug: string;
  productName: string;
  rating: number;
  title: string | null;
  body: string | null;
  status: ReviewStatus;
  rejectReason: string | null;
  createdAt: string;
  countsTowardRating: boolean;
  reply: ReviewReply | null;
};
export type AwaitingProduct = {
  productSlug: string;
  productName: string;
  skuCode: string;
  orderKey: string;
  deliveredAt: string | null;
};
export type ProductRating = { slug: string; count: number; average: number | null };

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

/**
 * Published reviews and the real rating summary for a product page. Never throws: an unavailable
 * endpoint (or a product the API does not know) yields null so the product page renders without
 * breaking and without any rating.
 */
export async function loadPublicReviews(slug: string, size = 10): Promise<PublicReviewPage | null> {
  try {
    const response = await fetch(
      `${apiBase()}/api/v1/catalog/products/${encodeURIComponent(slug)}/reviews?page=0&size=${size}`,
      { headers: { Accept: "application/json" }, cache: "no-store", signal: AbortSignal.timeout(4000) },
    );
    if (!response.ok) return null;
    const page = await response.json() as PublicReviewPage;
    if (!page || !Array.isArray(page.items) || !page.summary || typeof page.summary.count !== "number") return null;
    return page;
  } catch {
    return null;
  }
}

/** Rating usable for JSON-LD: only when there is at least one counted review and a real average. */
export function ratingForSeo(page: PublicReviewPage | null): { average: number; count: number } | null {
  if (!page) return null;
  const { count, average } = page.summary;
  if (!(count > 0) || average === null || !Number.isFinite(average)) return null;
  return { average, count };
}
