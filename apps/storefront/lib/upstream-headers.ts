// Shared helpers for BFF routes that proxy to the commerce API.

/**
 * The hosting edge proxy appends the real peer address as the right-most
 * x-forwarded-for entry; everything to its left is client-controlled.
 * Forward only that single address (or nothing).
 */
export function clientForwardedFor(headers: Headers): string | undefined {
  const raw = headers.get("x-forwarded-for");
  if (!raw) return undefined;
  const last = raw.split(",").pop()?.trim();
  if (!last || last.length > 45 || !/^[0-9a-fA-F:.]+$/.test(last)) return undefined;
  return last;
}

export function setClientForwardedFor(target: Headers, source: Headers) {
  target.delete("x-forwarded-for");
  const client = clientForwardedFor(source);
  if (client) target.set("x-forwarded-for", client);
  setUserAgent(target, source);
}

/** Forward the browser User-Agent (capped) so the API can label sessions/devices. */
export function setUserAgent(target: Headers, source: Headers) {
  target.delete("user-agent");
  const agent = source.get("user-agent")?.trim();
  if (agent) target.set("user-agent", agent.slice(0, 512));
}

/** Copy every upstream Set-Cookie (they cannot be merged into one header value). */
export function appendSetCookies(from: Headers, to: Headers) {
  for (const cookie of from.getSetCookie()) {
    to.append("set-cookie", cookie);
  }
}
