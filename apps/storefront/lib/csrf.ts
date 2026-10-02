// Reuse the double-submit cookie. Only bootstrap if it is missing; rotating it
// on every mutation invalidates requests already in flight in another tab.
let pending: Promise<string> | null = null;

function existingToken(): string | null {
  const value = document.cookie.split("; ")
    .find((cookie) => cookie.startsWith("29harf_csrf="))?.slice("29harf_csrf=".length);
  return value && /^[A-Za-z0-9_-]{43}$/.test(value) ? value : null;
}

async function bootstrap(): Promise<string> {
  const existing = existingToken();
  if (existing) return existing;
  const response = await fetch("/api/account/csrf", {
    credentials: "include",
    cache: "no-store",
  });
  if (!response.ok) throw new Error("İşlem güvenlik anahtarı alınamadı.");
  return (await response.json() as { token: string }).token;
}

export async function csrfToken(): Promise<string> {
  const existing = existingToken();
  if (existing) return existing;
  if (!pending) {
    // Web Locks serialize the first cookie creation across same-origin tabs.
    // The shared promise also covers concurrent callers in browsers without it.
    pending = (navigator.locks
      ? navigator.locks.request("29harf-csrf-bootstrap", bootstrap)
      : bootstrap()).finally(() => { pending = null; });
  }
  return pending;
}
