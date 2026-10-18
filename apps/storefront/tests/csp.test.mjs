import { test } from "node:test";
import assert from "node:assert/strict";
import {
  buildContentSecurityPolicy,
  createNonce,
  cspHeaderName,
  parseCspMode,
  parseOrigins,
} from "../../../packages/ui/src/csp.ts";

const directive = (policy, name) => policy.split(";").map((part) => part.trim()).find((part) => part.startsWith(`${name} `));

test("script-src is nonce + strict-dynamic without unsafe-inline or unsafe-eval in production", () => {
  const nonce = createNonce();
  const policy = buildContentSecurityPolicy({ nonce });
  assert.equal(directive(policy, "script-src"), `script-src 'self' 'nonce-${nonce}' 'strict-dynamic'`);
  assert.equal(directive(policy, "style-src"), `style-src 'self' 'nonce-${nonce}'`);
  assert.equal(directive(policy, "style-src-attr"), "style-src-attr 'unsafe-inline'");
  assert.equal(directive(policy, "frame-ancestors"), "frame-ancestors 'self'");
  assert.equal(directive(policy, "object-src"), "object-src 'none'");
  assert.equal(directive(policy, "connect-src"), "connect-src 'self'");
  assert.ok(!policy.includes("upgrade-insecure-requests"));
});

test("development adds only what React and HMR need", () => {
  const policy = buildContentSecurityPolicy({ nonce: createNonce(), dev: true });
  assert.match(directive(policy, "script-src"), /'unsafe-eval'/);
  assert.match(directive(policy, "connect-src"), /ws:/);
  assert.match(directive(policy, "style-src"), /'unsafe-inline'/);
});

test("media origins reach img-src and media-src; connect and form-action origins stay separate", () => {
  const policy = buildContentSecurityPolicy({
    nonce: createNonce(),
    mediaOrigins: ["https://cdn.example.test"],
    connectOrigins: ["https://vitals.example.test"],
    formActionOrigins: ["https://pay.example.test"],
  });
  assert.match(directive(policy, "img-src"), /'self' data: blob: https:\/\/cdn\.example\.test/);
  assert.match(directive(policy, "media-src"), /https:\/\/cdn\.example\.test/);
  assert.match(directive(policy, "connect-src"), /https:\/\/vitals\.example\.test/);
  assert.ok(!directive(policy, "connect-src").includes("cdn.example.test"));
  assert.match(directive(policy, "form-action"), /https:\/\/pay\.example\.test/);
});

test("nonces are random per call and a hostile nonce is refused", () => {
  assert.notEqual(createNonce(), createNonce());
  assert.match(createNonce(), /^[A-Za-z0-9+/]+=*$/);
  assert.throws(() => buildContentSecurityPolicy({ nonce: "x'; script-src *" }));
});

test("origin lists keep only clean http(s) origins", () => {
  assert.deepEqual(
    parseOrigins("https://cdn.example.test/path/img.png, javascript:alert(1) 'unsafe-inline' ftp://x.test", undefined, "http://127.0.0.1:9000"),
    ["https://cdn.example.test", "http://127.0.0.1:9000"],
  );
  assert.deepEqual(parseOrigins(undefined, ""), []);
});

test("mode parsing defaults to enforce and maps to the right header", () => {
  assert.equal(parseCspMode(undefined), "enforce");
  assert.equal(parseCspMode("garbage"), "enforce");
  assert.equal(parseCspMode(" Report-Only "), "report-only");
  assert.equal(parseCspMode("OFF"), "off");
  assert.equal(cspHeaderName("enforce"), "Content-Security-Policy");
  assert.equal(cspHeaderName("report-only"), "Content-Security-Policy-Report-Only");
});

test("report path adds report-uri and report-to only when given, and a hostile path is refused", () => {
  const plain = buildContentSecurityPolicy({ nonce: createNonce() });
  assert.ok(!plain.includes("report-uri"));
  assert.ok(!plain.includes("report-to"));
  const reporting = buildContentSecurityPolicy({ nonce: createNonce(), reportPath: "/api/csp-report" });
  assert.equal(directive(reporting, "report-uri"), "report-uri /api/csp-report");
  assert.equal(directive(reporting, "report-to"), "report-to csp-endpoint");
  assert.throws(() => buildContentSecurityPolicy({ nonce: createNonce(), reportPath: "/x; script-src *" }));
  assert.throws(() => buildContentSecurityPolicy({ nonce: createNonce(), reportPath: "https://evil.test/r" }));
});
