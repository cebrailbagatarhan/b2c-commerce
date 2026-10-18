// CSP violation reports (storefront and staff panel). Pure helpers, no framework imports, so
// node --test can load this file directly; the apps' /api/csp-report route handlers wire them up.
//
// Privacy contract: a logged violation carries only the directive, the ORIGIN (never the full URL or
// query) of the blocked resource and of the script that triggered it, the FIRST path segment of the
// page, the disposition and line/column numbers. Script samples, referrers, cookies, user agent and
// client address are never read or logged.

export const CSP_REPORT_PATH = "/api/csp-report";
export const CSP_REPORT_GROUP = "csp-endpoint";
/** Browsers batch reports; anything larger than this is not a CSP report from our own pages. */
export const CSP_REPORT_MAX_BYTES = 16_384;
/** Violations logged per request body; the rest of a batch is dropped. */
export const CSP_REPORT_MAX_PER_BODY = 10;

const REPORT_CONTENT_TYPES = new Set(["application/csp-report", "application/reports+json", "application/json"]);

/** Non-URL values browsers put into blocked-uri / blockedURL. */
const BLOCKED_KEYWORDS = new Set(["inline", "eval", "wasm-eval", "self", "data", "blob", "trusted-types-policy", "trusted-types-sink"]);

export type CspViolation = {
  directive: string;
  blocked: string;
  source: string | null;
  page: string;
  disposition: "enforce" | "report";
  line: number | null;
  column: number | null;
};

/** STOREFRONT_CSP_REPORTING / ADMIN_CSP_REPORTING: only an explicit "true" turns reporting on. */
export function parseReportingEnabled(value: string | undefined): boolean {
  return (value ?? "").trim().toLowerCase() === "true";
}

/** Reporting-Endpoints response header value for the report-to group. */
export function reportingEndpointsHeader(path: string = CSP_REPORT_PATH): string {
  return `${CSP_REPORT_GROUP}="${path}"`;
}

export function isReportContentType(value: string | null): boolean {
  const type = (value ?? "").split(";")[0].trim().toLowerCase();
  return REPORT_CONTENT_TYPES.has(type);
}

function text(value: unknown): string | null {
  return typeof value === "string" && value.length > 0 ? value : null;
}

function position(value: unknown): number | null {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 && value <= 10_000_000 ? value : null;
}

/** First token of a directive, lower case; anything that is not a plain directive name is "unknown". */
function directiveName(...values: unknown[]): string {
  for (const value of values) {
    const token = text(value)?.trim().split(/\s+/)[0]?.toLowerCase();
    if (token && /^[a-z][a-z-]{0,39}$/.test(token)) return token;
  }
  return "unknown";
}

/** A URL becomes its origin; browser keywords stay; everything else collapses to a fixed word. */
function originOnly(value: unknown, fallback: string): string {
  const raw = text(value)?.trim();
  if (!raw) return fallback;
  const keyword = raw.toLowerCase().replace(/:$/, "");
  if (BLOCKED_KEYWORDS.has(keyword)) return keyword;
  try {
    const url = new URL(raw);
    if (url.protocol === "http:" || url.protocol === "https:" || url.protocol === "ws:" || url.protocol === "wss:") {
      return url.origin;
    }
    return url.protocol.replace(/:$/, "").slice(0, 20) || "other";
  } catch {
    return "other";
  }
}

/** Only the first path segment: /urun/ornek-defter -> /urun, /hesabim/siparis/X -> /hesabim. */
function pageSection(value: unknown): string {
  const raw = text(value);
  if (!raw) return "unknown";
  try {
    const segment = new URL(raw).pathname.split("/").filter(Boolean)[0];
    if (!segment) return "/";
    return /^[a-z0-9-]{1,40}$/.test(segment) ? `/${segment}` : "/other";
  } catch {
    return "unknown";
  }
}

function fromLegacy(report: Record<string, unknown>): CspViolation {
  return {
    directive: directiveName(report["effective-directive"], report["violated-directive"]),
    blocked: originOnly(report["blocked-uri"], "unknown"),
    source: report["source-file"] === undefined ? null : originOnly(report["source-file"], "unknown"),
    page: pageSection(report["document-uri"]),
    disposition: report.disposition === "report" ? "report" : "enforce",
    line: position(report["line-number"]),
    column: position(report["column-number"]),
  };
}

function fromReportingApi(body: Record<string, unknown>): CspViolation {
  return {
    directive: directiveName(body.effectiveDirective, body.violatedDirective),
    blocked: originOnly(body.blockedURL, "unknown"),
    source: body.sourceFile === undefined ? null : originOnly(body.sourceFile, "unknown"),
    page: pageSection(body.documentURL),
    disposition: body.disposition === "report" ? "report" : "enforce",
    line: position(body.lineNumber),
    column: position(body.columnNumber),
  };
}

function record(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value) ? (value as Record<string, unknown>) : null;
}

/**
 * Accepts both shapes browsers send: the legacy report-uri body {"csp-report": {...}} and the
 * Reporting API batch [{type: "csp-violation", body: {...}}, ...]. Other report types and malformed
 * entries are skipped; at most CSP_REPORT_MAX_PER_BODY violations are returned.
 */
export function parseCspReports(payload: unknown): CspViolation[] {
  const legacy = record(record(payload)?.["csp-report"]);
  if (legacy) return [fromLegacy(legacy)];
  if (!Array.isArray(payload)) return [];
  const violations: CspViolation[] = [];
  for (const entry of payload) {
    if (violations.length >= CSP_REPORT_MAX_PER_BODY) break;
    const item = record(entry);
    const body = record(item?.body);
    if (item?.type === "csp-violation" && body) violations.push(fromReportingApi(body));
  }
  return violations;
}

/**
 * Fixed-window limiter for one process. take() says whether a violation may be logged; when a new
 * window starts, it hands back how many were dropped in the previous one so the caller can log that once.
 */
export function createWindowLimiter(max: number, windowMs: number, now: () => number = Date.now) {
  let windowStart = now();
  let used = 0;
  let dropped = 0;
  return {
    take(): { allowed: boolean; droppedInPreviousWindow: number } {
      const current = now();
      let droppedInPreviousWindow = 0;
      if (current - windowStart >= windowMs) {
        droppedInPreviousWindow = dropped;
        windowStart = current;
        used = 0;
        dropped = 0;
      }
      if (used < max) {
        used += 1;
        return { allowed: true, droppedInPreviousWindow };
      }
      dropped += 1;
      return { allowed: false, droppedInPreviousWindow };
    },
  };
}

type Limiter = ReturnType<typeof createWindowLimiter>;

export type CspReportHandlerOptions = {
  app: "storefront" | "admin";
  enabled: boolean;
  limiter: Limiter;
  /** One JSON line per call; defaults to console.warn so it lands in the platform log. */
  log?: (line: string) => void;
};

/**
 * POST /api/csp-report. Always answers 204 for an accepted or ignored report (browsers do not read the
 * response), 413 for an oversized body and 415 for a non-report content type. Nothing is forwarded to
 * the commerce API and no request header other than Content-Type/Content-Length is read.
 */
export async function handleCspReport(request: Request, options: CspReportHandlerOptions): Promise<Response> {
  const log = options.log ?? ((line: string) => console.warn(line));
  if (!options.enabled) return new Response(null, { status: 204 });
  if (!isReportContentType(request.headers.get("content-type"))) return new Response(null, { status: 415 });

  const declared = Number(request.headers.get("content-length") ?? "0");
  if (declared > CSP_REPORT_MAX_BYTES) return new Response(null, { status: 413 });
  const raw = await request.arrayBuffer();
  if (raw.byteLength > CSP_REPORT_MAX_BYTES) return new Response(null, { status: 413 });

  let payload: unknown;
  try {
    payload = JSON.parse(new TextDecoder().decode(raw));
  } catch {
    return new Response(null, { status: 204 });
  }

  for (const violation of parseCspReports(payload)) {
    const { allowed, droppedInPreviousWindow } = options.limiter.take();
    if (droppedInPreviousWindow > 0) {
      log(JSON.stringify({ event: "csp_violation_dropped", app: options.app, count: droppedInPreviousWindow }));
    }
    if (allowed) log(JSON.stringify({ event: "csp_violation", app: options.app, ...violation }));
  }
  return new Response(null, { status: 204 });
}
