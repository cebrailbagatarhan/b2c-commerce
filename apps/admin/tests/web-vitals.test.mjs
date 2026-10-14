import { test } from "node:test";
import assert from "node:assert/strict";
import { formatVital, groupByRoute, thresholdText, worstSeverity } from "../lib/web-vitals.ts";

const row = (route, metric, device, rating, lowSample = false) => ({
  route, metric, device, samples: lowSample ? 5 : 100, p75: 1000, rating, good: 0, needsImprovement: 0, poor: 0, lowSample,
});

test("time metrics switch from milliseconds to seconds at one second; CLS is unitless", () => {
  assert.equal(formatVital("LCP", 850), "850 ms");
  assert.equal(formatVital("LCP", 2450), "2,45 sn");
  assert.equal(formatVital("INP", 199.6), "200 ms");
  assert.equal(formatVital("CLS", 0.0831), "0,083");
  assert.equal(formatVital("LCP", null), "—");
});

test("thresholds are shown with the same formatting as values", () => {
  assert.deepEqual(thresholdText({ metric: "LCP", unit: "ms", good: 2500, poor: 4000 }), { good: "≤ 2,5 sn", poor: "> 4 sn" });
  assert.deepEqual(thresholdText({ metric: "CLS", unit: "", good: 0.1, poor: 0.25 }), { good: "≤ 0,100", poor: "> 0,250" });
  assert.deepEqual(thresholdText({ metric: "INP", unit: "ms", good: 200, poor: 500 }), { good: "≤ 200 ms", poor: "> 500 ms" });
});

test("rows are grouped per route and unreliable samples do not decide the severity", () => {
  const groups = groupByRoute([
    row("/", "LCP", "mobile", "good"),
    row("/", "LCP", "desktop", "poor", true),
    row("/urun/[slug]", "LCP", "mobile", "needs-improvement"),
    row("/urun/[slug]", "INP", "mobile", "poor"),
  ]);
  assert.deepEqual(groups.map((g) => g.route), ["/", "/urun/[slug]"]);
  assert.equal(groups[0].cells.get("LCP:desktop").rating, "poor");
  assert.equal(worstSeverity(groups[0]), 0); // the only poor row has too few samples
  assert.equal(worstSeverity(groups[1]), 2);
});
