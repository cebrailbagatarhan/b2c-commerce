import type { Page } from "@playwright/test";

// Collects Content-Security-Policy violations of a page: the browser's `securitypolicyviolation`
// events (also for Report-Only policies) and console messages that mention the policy.
// Shared by the storefront e2e and the staff panel admin-e2e suites (copied, not imported, so each
// suite stays independent): keep both files identical.
export type CspGuard = { violations: () => string[] };

export async function watchCsp(page: Page): Promise<CspGuard> {
  const seen: string[] = [];
  await page.exposeFunction("__reportCspViolation", (detail: string) => {
    seen.push(detail);
  });
  await page.addInitScript(() => {
    document.addEventListener("securitypolicyviolation", (event) => {
      const report = event as SecurityPolicyViolationEvent;
      const globalScope = window as unknown as { __reportCspViolation?: (detail: string) => void };
      globalScope.__reportCspViolation?.(
        `${report.effectiveDirective} blocked ${report.blockedURI || "inline"} at ${report.sourceFile || "document"}:${report.lineNumber} (${report.disposition})`,
      );
    });
  });
  page.on("console", (message) => {
    if (/content[- ]security[- ]policy/i.test(message.text())) seen.push(`console: ${message.text()}`);
  });
  return { violations: () => [...seen] };
}
