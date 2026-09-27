/** Keep post-login navigation on this storefront, including browser URL normalization. */
export function safeNext(value: string | string[] | undefined): string | null {
  const candidate = Array.isArray(value) ? value[0] : value;
  if (!candidate || !candidate.startsWith("/") || candidate.startsWith("//")) return null;
  // Browsers normalize backslashes into slashes and strip control characters.
  if (/[\\\u0000-\u001f\u007f]/.test(candidate)) return null;
  return candidate;
}
