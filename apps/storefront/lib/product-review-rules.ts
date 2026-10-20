import { brand } from "@29harf/ui/brand";

/**
 * Pure helpers for verified product reviews. The backend enforces the same rules and is
 * authoritative; these give instant feedback and keep the UI honest (no invented stars).
 */

// Same contact-detail filters as product-qa-rules.ts and the backend (ProductQaRules.contactProblem).
// Kept local so this module stays dependency-free for node:test.
const URL_PATTERN = /(https?:\/\/|ftp:\/\/|www\.|\b[a-z0-9-]+\.(com|net|org|info|biz|ru|tr|io|co|me|xyz|shop|site|online|link|ly|app|store|click|top)\b)/i;
const EMAIL_PATTERN = /[^\s@]+\s*(@|\(at\)|\[at\])\s*[^\s@]+/i;
const PHONE_PATTERN = /(?:\+?\d[\s().-]*){9,}/;

export const REVIEW_TITLE_MIN = 3;
export const REVIEW_TITLE_MAX = 120;
export const REVIEW_BODY_MIN = 10;
export const REVIEW_BODY_MAX = 2000;
export const STORE_AUTHOR = brand.name;

export type ReviewStatus = "PENDING" | "PUBLISHED" | "REJECTED" | "HIDDEN";

export function normalizeReviewText(raw: string): string {
  return raw.replace(/[\p{Cc}\p{Cf}]/gu, " ").replace(/\s+/g, " ").trim();
}

function contactProblem(text: string, where: string): string | null {
  if (URL_PATTERN.test(text)) return `${where} web adresi veya bağlantı olamaz. Lütfen bağlantıyı kaldır.`;
  if (EMAIL_PATTERN.test(text)) return `${where} e-posta adresi olamaz. Kişisel bilgilerini paylaşma.`;
  if (PHONE_PATTERN.test(text)) return `${where} telefon numarası olamaz. Kişisel bilgilerini paylaşma.`;
  return null;
}

/** Turkish message when the review must not be sent, otherwise null. Title and text are optional. */
export function validateReview(rating: number, titleRaw: string, bodyRaw: string): string | null {
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) return "Lütfen 1 ile 5 arasında bir puan seç.";
  const title = normalizeReviewText(titleRaw);
  if (title) {
    if (title.length < REVIEW_TITLE_MIN || title.length > REVIEW_TITLE_MAX) {
      return `Başlık ${REVIEW_TITLE_MIN} ile ${REVIEW_TITLE_MAX} karakter arasında olmalı.`;
    }
    const problem = contactProblem(title, "Başlıkta");
    if (problem) return problem;
  }
  const body = normalizeReviewText(bodyRaw);
  if (body) {
    if (body.length < REVIEW_BODY_MIN) return `Yorumun en az ${REVIEW_BODY_MIN} karakter olmalı ya da boş bırakılmalı.`;
    if (body.length > REVIEW_BODY_MAX) return `Yorumun en fazla ${REVIEW_BODY_MAX} karakter olabilir.`;
    if ((body.match(/\p{L}/gu)?.length ?? 0) < 5) return "Lütfen yorumunu açık bir cümleyle yaz.";
    const problem = contactProblem(body, "Yorumunda");
    if (problem) return problem;
  }
  return null;
}

export function newReviewRequestId(): string {
  const bytes = new Uint8Array(16);
  globalThis.crypto.getRandomValues(bytes);
  return `r-${Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("")}`;
}

/** "4,3" (Turkish decimal comma) from the server's one-decimal average. */
export function formatAverage(average: number): string {
  return average.toLocaleString("tr-TR", { minimumFractionDigits: 1, maximumFractionDigits: 1 });
}

/** Compact card label such as "4,3 (12)"; null unless there is at least one counted review. */
export function cardRatingLabel(rating: { count: number; average: number | null } | null | undefined): string | null {
  if (!rating || !(rating.count > 0) || rating.average === null || !Number.isFinite(rating.average)) return null;
  return `${formatAverage(rating.average)} (${rating.count})`;
}

export function starsLabel(rating: number): string {
  return `5 üzerinden ${rating} puan`;
}

export function reviewStatusLabel(status: ReviewStatus): string {
  switch (status) {
    case "PENDING": return "İnceleniyor";
    case "PUBLISHED": return "Yayımlandı";
    case "REJECTED": return "Yayımlanmadı";
    case "HIDDEN": return "Yayından kaldırıldı";
  }
}

export function distributionShare(count: number, total: number): number {
  if (!(total > 0) || !(count > 0)) return 0;
  return Math.round((count / total) * 100);
}
