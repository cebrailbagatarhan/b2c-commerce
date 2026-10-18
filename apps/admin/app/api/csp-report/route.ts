import { createWindowLimiter, handleCspReport, parseReportingEnabled } from "@29harf/ui/csp-report";

export const dynamic = "force-dynamic";

// CSP violation reports from staff panel pages (report-uri/report-to set in proxy.ts when
// ADMIN_CSP_REPORTING=true). Sanitized and logged here; never forwarded to the commerce API.
// One limiter per server process: at most 120 logged violations per minute.
const limiter = createWindowLimiter(120, 60_000);

export async function POST(request: Request) {
  return handleCspReport(request, {
    app: "admin",
    enabled: parseReportingEnabled(process.env.ADMIN_CSP_REPORTING),
    limiter,
  });
}
