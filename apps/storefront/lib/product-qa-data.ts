import type { QuestionStatus } from "@/lib/product-qa-rules";

export type QaAnswer = { author: string; body: string; answeredAt: string };
export type PublicQuestion = { key: string; askerDisplay: string; question: string; askedAt: string; answer: QaAnswer | null };
export type PublicQuestionPage = { items: PublicQuestion[]; page: number; size: number; totalItems: number; hasMore: boolean };
export type MyQuestion = {
  key: string;
  productSlug: string;
  productName: string;
  question: string;
  status: QuestionStatus;
  rejectReason: string | null;
  askedAt: string;
  answer: QaAnswer | null;
};

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

/**
 * Published Q&A for a product page. Never throws: an unavailable endpoint (or a product the API
 * does not know) yields null so the product page renders without breaking.
 */
export async function loadPublicQuestions(slug: string, size = 10): Promise<PublicQuestionPage | null> {
  try {
    const response = await fetch(
      `${apiBase()}/api/v1/catalog/products/${encodeURIComponent(slug)}/questions?page=0&size=${size}`,
      { headers: { Accept: "application/json" }, cache: "no-store", signal: AbortSignal.timeout(4000) },
    );
    if (!response.ok) return null;
    const page = await response.json() as PublicQuestionPage;
    if (!page || !Array.isArray(page.items)) return null;
    return page;
  } catch {
    return null;
  }
}
