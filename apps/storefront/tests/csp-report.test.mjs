import { test } from "node:test";
import assert from "node:assert/strict";
import {
  CSP_REPORT_MAX_BYTES,
  CSP_REPORT_MAX_PER_BODY,
  createWindowLimiter,
  handleCspReport,
  parseCspReports,
  parseReportingEnabled,
  reportingEndpointsHeader,
} from "../../../packages/ui/src/csp-report.ts";

const legacy = {
  "csp-report": {
    "document-uri": "https://magaza.example.test/hesabim/siparis/ORD-123?token=secret",
    referrer: "https://ref.example.test/private",
    "violated-directive": "script-src-elem",
    "effective-directive": "script-src-elem",
    "original-policy": "default-src 'self'",
    disposition: "enforce",
    "blocked-uri": "https://evil.example.test/x.js?session=abc",
    "line-number": 12,
    "column-number": 4,
    "source-file": "https://magaza.example.test/_next/static/chunk.js?v=1",
    "script-sample": "alert(document.cookie)",
    "status-code": 200,
  },
};

const reportingApi = [
  {
    type: "csp-violation",
    age: 10,
    url: "https://magaza.example.test/urun/ornek-defter",
    user_agent: "Mozilla/5.0 private",
    body: {
      documentURL: "https://magaza.example.test/urun/ornek-defter?utm=x",
      effectiveDirective: "img-src",
      blockedURL: "https://cdn.example.test/a/b.png?sig=1",
      disposition: "report",
      sample: "",
      lineNumber: 1,
    },
  },
  { type: "deprecation", body: { message: "ignored" } },
  { type: "csp-violation", body: { documentURL: "https://magaza.example.test/", effectiveDirective: "script-src-elem", blockedURL: "inline" } },
];

test("legacy report-uri body keeps only directive, origins, first path segment and positions", () => {
  const [violation, ...rest] = parseCspReports(legacy);
  assert.equal(rest.length, 0);
  assert.deepEqual(violation, {
    directive: "script-src-elem",
    blocked: "https://evil.example.test",
    source: "https://magaza.example.test",
    page: "/hesabim",
    disposition: "enforce",
    line: 12,
    column: 4,
  });
  const serialized = JSON.stringify(violation);
  for (const secret of ["ORD-123", "token", "session", "cookie", "ref.example", "x.js", "chunk.js"]) {
    assert.ok(!serialized.includes(secret), `${secret} must not survive sanitizing`);
  }
});

test("Reporting API batches keep csp-violation entries only and map keywords", () => {
  const violations = parseCspReports(reportingApi);
  assert.deepEqual(violations, [
    { directive: "img-src", blocked: "https://cdn.example.test", source: null, page: "/urun", disposition: "report", line: 1, column: null },
    { directive: "script-src-elem", blocked: "inline", source: null, page: "/", disposition: "enforce", line: null, column: null },
  ]);
  assert.ok(!JSON.stringify(violations).includes("Mozilla"));
});

test("malformed or hostile values collapse to fixed words", () => {
  const [violation] = parseCspReports({
    "csp-report": {
      "document-uri": "not a url",
      "effective-directive": "script-src'; DROP",
      "blocked-uri": "javascript:alert(1)",
      "line-number": -5,
    },
  });
  assert.equal(violation.directive, "unknown");
  assert.equal(violation.blocked, "javascript");
  assert.equal(violation.page, "unknown");
  assert.equal(violation.line, null);
  assert.equal(parseCspReports({ "csp-report": { "document-uri": "https://x.test/%C3%BCr%C3%BCn/a" } })[0].page, "/other");
  assert.deepEqual(parseCspReports("nope"), []);
  assert.deepEqual(parseCspReports(null), []);
  assert.deepEqual(parseCspReports([{ type: "csp-violation", body: "x" }]), []);
});

test("a batch is capped", () => {
  const batch = Array.from({ length: 25 }, () => reportingApi[0]);
  assert.equal(parseCspReports(batch).length, CSP_REPORT_MAX_PER_BODY);
});

test("limiter allows max per window and reports drops once the next window starts", () => {
  let clock = 0;
  const limiter = createWindowLimiter(2, 1000, () => clock);
  assert.deepEqual(limiter.take(), { allowed: true, droppedInPreviousWindow: 0 });
  assert.deepEqual(limiter.take(), { allowed: true, droppedInPreviousWindow: 0 });
  assert.deepEqual(limiter.take(), { allowed: false, droppedInPreviousWindow: 0 });
  assert.deepEqual(limiter.take(), { allowed: false, droppedInPreviousWindow: 0 });
  clock = 1000;
  assert.deepEqual(limiter.take(), { allowed: true, droppedInPreviousWindow: 2 });
  assert.deepEqual(limiter.take(), { allowed: true, droppedInPreviousWindow: 0 });
});

test("reporting flag and endpoint header", () => {
  assert.equal(parseReportingEnabled(undefined), false);
  assert.equal(parseReportingEnabled("1"), false);
  assert.equal(parseReportingEnabled(" TRUE "), true);
  assert.equal(reportingEndpointsHeader(), 'csp-endpoint="/api/csp-report"');
});

function post(body, contentType = "application/csp-report", extraHeaders = {}) {
  return new Request("https://magaza.example.test/api/csp-report", {
    method: "POST",
    headers: { "content-type": contentType, ...extraHeaders },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

test("handler logs sanitized lines, accepts both content types and never fails a report", async () => {
  const lines = [];
  const options = { app: "storefront", enabled: true, limiter: createWindowLimiter(100, 60_000), log: (line) => lines.push(line) };
  assert.equal((await handleCspReport(post(legacy), options)).status, 204);
  assert.equal((await handleCspReport(post(reportingApi, "application/reports+json"), options)).status, 204);
  assert.equal((await handleCspReport(post("{not json"), options)).status, 204);
  assert.equal(lines.length, 3);
  const first = JSON.parse(lines[0]);
  assert.equal(first.event, "csp_violation");
  assert.equal(first.app, "storefront");
  assert.equal(first.blocked, "https://evil.example.test");
  assert.ok(!lines.join("\n").includes("secret"));
});

test("handler rejects wrong content type and oversized bodies and is silent when disabled", async () => {
  const lines = [];
  const log = (line) => lines.push(line);
  const enabled = { app: "admin", enabled: true, limiter: createWindowLimiter(100, 60_000), log };
  assert.equal((await handleCspReport(post(legacy, "text/plain"), enabled)).status, 415);
  const big = JSON.stringify({ "csp-report": { pad: "x".repeat(CSP_REPORT_MAX_BYTES) } });
  assert.equal((await handleCspReport(post(big), enabled)).status, 413);
  const disabled = { ...enabled, enabled: false };
  assert.equal((await handleCspReport(post(legacy), disabled)).status, 204);
  assert.equal(lines.length, 0);
});

test("handler logs a single drop summary after a flood", async () => {
  let clock = 0;
  const lines = [];
  const options = { app: "storefront", enabled: true, limiter: createWindowLimiter(1, 1000, () => clock), log: (line) => lines.push(line) };
  for (let i = 0; i < 4; i += 1) await handleCspReport(post(legacy), options);
  assert.equal(lines.length, 1);
  clock = 1000;
  await handleCspReport(post(legacy), options);
  assert.deepEqual(lines.slice(1).map((line) => JSON.parse(line).event), ["csp_violation_dropped", "csp_violation"]);
  assert.equal(JSON.parse(lines[1]).count, 3);
});
