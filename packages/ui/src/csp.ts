// Content-Security-Policy builder shared by the storefront and the staff panel (their proxy.ts).
// Kept free of framework imports and of TypeScript-only syntax so node --test can load it directly.
//
// Scripts: 'self' + a per-request nonce + 'strict-dynamic' (Next.js applies the nonce to its own
// bootstrap scripts when it finds it in the request's CSP header). No 'unsafe-inline' for scripts.
// Styles: nonce for <style> elements; inline style="" attributes (React style props) stay allowed
// through style-src-attr only, because they cannot run script.

export type CspMode = "enforce" | "report-only" | "off";

export interface CspOptions {
  nonce: string;
  /** NODE_ENV === "development": React needs eval for stack reconstruction, HMR needs websockets. */
  dev?: boolean;
  /** Extra origins for img-src / media-src (CDN or S3 media host). */
  mediaOrigins?: string[];
  /** Extra origins for connect-src (same-origin BFF is always allowed). */
  connectOrigins?: string[];
  /** Extra origins for form-action (e.g. a hosted payment page); same-origin is always allowed. */
  formActionOrigins?: string[];
  /** Same-origin path that receives violation reports (report-uri + report-to); omitted = no reporting. */
  reportPath?: string;
}

/** 128 random bits, base64. crypto.getRandomValues exists in the Edge and Node runtimes alike. */
export function createNonce(): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

/** Reads CSP_MODE style values; anything unknown falls back to enforce. */
export function parseCspMode(value: string | undefined): CspMode {
  const normalized = (value ?? "").trim().toLowerCase();
  if (normalized === "off" || normalized === "report-only") return normalized;
  return "enforce";
}

/**
 * Turns a comma/space separated list of URLs or origins into clean origins. Only http(s) origins
 * survive: a CSP value is built from env, so anything that is not a plain origin is dropped
 * instead of being spliced into the header.
 */
export function parseOrigins(...values: Array<string | undefined>): string[] {
  const origins = new Set<string>();
  for (const value of values) {
    for (const part of (value ?? "").split(/[\s,]+/)) {
      if (!part) continue;
      try {
        const url = new URL(part);
        if (url.protocol === "https:" || url.protocol === "http:") origins.add(url.origin);
      } catch {
        // Not a URL: ignore.
      }
    }
  }
  return [...origins];
}

export function buildContentSecurityPolicy(options: CspOptions): string {
  const { nonce, dev = false } = options;
  if (!/^[A-Za-z0-9+/=_-]+$/.test(nonce)) throw new Error("Invalid CSP nonce.");
  const media = options.mediaOrigins ?? [];
  const connect = options.connectOrigins ?? [];
  const formAction = options.formActionOrigins ?? [];
  if (options.reportPath !== undefined && !/^\/[A-Za-z0-9/_-]{1,100}$/.test(options.reportPath)) {
    throw new Error("Invalid CSP report path.");
  }

  const directives: Array<[string, string[]]> = [
    ["default-src", ["'self'"]],
    ["script-src", ["'self'", `'nonce-${nonce}'`, "'strict-dynamic'", ...(dev ? ["'unsafe-eval'"] : [])]],
    ["style-src", ["'self'", dev ? "'unsafe-inline'" : `'nonce-${nonce}'`]],
    ["style-src-attr", ["'unsafe-inline'"]],
    ["img-src", ["'self'", "data:", "blob:", ...media]],
    ["media-src", ["'self'", "blob:", ...media]],
    ["font-src", ["'self'", "data:"]],
    ["connect-src", ["'self'", ...connect, ...(dev ? ["ws:", "wss:"] : [])]],
    ["object-src", ["'none'"]],
    ["base-uri", ["'self'"]],
    ["form-action", ["'self'", ...formAction]],
    ["frame-ancestors", ["'self'"]],
    // report-uri is the fallback for browsers without the Reporting API; report-to names the group
    // declared in the Reporting-Endpoints response header.
    ...(options.reportPath ? ([["report-uri", [options.reportPath]], ["report-to", ["csp-endpoint"]]] as Array<[string, string[]]>) : []),
  ];
  return directives.map(([name, sources]) => `${name} ${sources.join(" ")}`).join("; ");
}

export function cspHeaderName(mode: CspMode): string {
  return mode === "report-only" ? "Content-Security-Policy-Report-Only" : "Content-Security-Policy";
}
