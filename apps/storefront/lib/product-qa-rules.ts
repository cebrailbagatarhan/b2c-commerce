import { brand } from "@29harf/ui/brand";

/**
 * Pure helpers for product Q&A. The backend enforces the same rules (and is authoritative);
 * these exist to give instant feedback and to keep the UI safe if an upstream value ever looks
 * like a full name or contact detail.
 */

export const QUESTION_MIN = 10;
export const QUESTION_MAX = 1000;
export const ANONYMOUS_ASKER = "Müşteri";
export const STAFF_AUTHOR = brand.name;

const URL_PATTERN = /(https?:\/\/|ftp:\/\/|www\.|\b[a-z0-9-]+\.(com|net|org|info|biz|ru|tr|io|co|me|xyz|shop|site|online|link|ly|app|store|click|top)\b)/i;
const EMAIL_PATTERN = /[^\s@]+\s*(@|\(at\)|\[at\])\s*[^\s@]+/i;
const PHONE_PATTERN = /(?:\+?\d[\s().-]*){9,}/;

export function normalizeQuestion(raw: string): string {
  return raw.replace(/[\p{Cc}\p{Cf}]/gu, " ").replace(/\s+/g, " ").trim();
}

/** Returns a Turkish message when the question must not be sent, otherwise null. */
export function validateQuestion(raw: string): string | null {
  const text = normalizeQuestion(raw);
  if (text.length < QUESTION_MIN) return `Sorun en az ${QUESTION_MIN} karakter olmalı.`;
  if (text.length > QUESTION_MAX) return `Sorun en fazla ${QUESTION_MAX} karakter olabilir.`;
  if (URL_PATTERN.test(text)) return "Sorunda web adresi veya bağlantı olamaz. Lütfen bağlantıyı kaldır.";
  if (EMAIL_PATTERN.test(text)) return "Sorunda e-posta adresi olamaz. Kişisel bilgilerini paylaşma.";
  if (PHONE_PATTERN.test(text)) return "Sorunda telefon numarası olamaz. Kişisel bilgilerini paylaşma.";
  const letters = text.match(/\p{L}/gu)?.length ?? 0;
  if (letters < 5) return "Lütfen sorunu açık bir cümleyle yaz.";
  return null;
}

function initial(part: string): string | null {
  const first = Array.from(part)[0];
  if (!first || !/\p{L}/u.test(first)) return null;
  return first.toLocaleUpperCase("tr");
}

/** "Ayşe Yılmaz" -> "A*** Y."; single name -> "A***"; unknown -> "Müşteri". */
export function maskName(fullName: string | null | undefined): string {
  const parts = (fullName ?? "").trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return ANONYMOUS_ASKER;
  const first = initial(parts[0]);
  if (!first) return ANONYMOUS_ASKER;
  if (parts.length === 1) return `${first}***`;
  const last = initial(parts[parts.length - 1]);
  return last ? `${first}*** ${last}.` : `${first}***`;
}

const MASKED = /^\p{L}\*{3}( \p{L}\.)?$/u;

/**
 * Label shown next to a public question. Already masked values pass through; anything that looks
 * like an e-mail, a number or an unmasked name is masked again or replaced by "Müşteri".
 */
export function askerLabel(raw: string | null | undefined): string {
  const value = (raw ?? "").trim();
  if (!value || value === ANONYMOUS_ASKER) return ANONYMOUS_ASKER;
  if (MASKED.test(value)) return value;
  if (/[@\d]/.test(value) || value.length > 40) return ANONYMOUS_ASKER;
  return maskName(value);
}

export function newRequestId(): string {
  const bytes = new Uint8Array(16);
  globalThis.crypto.getRandomValues(bytes);
  return `q-${Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("")}`;
}

export type QuestionStatus = "PENDING" | "PUBLISHED" | "REJECTED" | "HIDDEN";

export function statusLabel(status: QuestionStatus): string {
  switch (status) {
    case "PENDING": return "İnceleniyor";
    case "PUBLISHED": return "Yayımlandı";
    case "REJECTED": return "Yayımlanmadı";
    case "HIDDEN": return "Yayından kaldırıldı";
  }
}
