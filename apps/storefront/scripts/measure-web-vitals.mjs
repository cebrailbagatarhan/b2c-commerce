// Lab measurement of LCP and CLS on key storefront pages (N20). Not a CI gate and not field data:
// it cannot say anything about INP, real devices, real networks or the production CDN.
//
//   npm run build && npm run measure:vitals
//
// Starts `next start` on a free-ish local port in fixture catalog mode, drives Chromium through
// Playwright with explicit CPU/network throttling, and writes test-results/web-vitals.json.
// Options: --runs=5  --port=3790  --pages=/,/kategori/kirtasiye   (comma list overrides the default pages)

import { spawn } from "node:child_process";
import { mkdir, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { chromium, devices } from "@playwright/test";

const args = Object.fromEntries(process.argv.slice(2).filter((a) => a.startsWith("--")).map((a) => {
  const [key, value = "true"] = a.slice(2).split("=");
  return [key, value];
}));
const runs = Math.max(1, Number(args.runs ?? 5));
const port = Number(args.port ?? 3790);
const pages = (args.pages ?? "/,/kategori/kirtasiye,/urun/daily-grid-defter,/arama?q=defter").split(",");
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const require = createRequire(import.meta.url);

// Throttling follows the Lighthouse "mobile slow 4G" simulation order of magnitude but is applied
// with CDP (applied throttling, not simulated), so absolute numbers are not comparable to Lighthouse.
const profiles = [
  {
    name: "mobile-4g-cpu4x",
    description: "Pixel 7 emulation, 4x CPU slowdown, 1.6 Mbps down / 750 Kbps up, 150 ms RTT",
    context: { ...devices["Pixel 7"] },
    cpuSlowdown: 4,
    network: { offline: false, latency: 150, downloadThroughput: (1.6 * 1024 * 1024) / 8, uploadThroughput: (750 * 1024) / 8 },
  },
  {
    name: "desktop-unthrottled",
    description: "1440x900, no CPU or network throttling (localhost)",
    context: { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 },
    cpuSlowdown: 1,
    network: null,
  },
];

const initScript = () => {
  window.__vitals = { lcp: null, lcpElement: null, shifts: [] };
  new PerformanceObserver((list) => {
    for (const entry of list.getEntries()) {
      window.__vitals.lcp = entry.startTime;
      window.__vitals.lcpElement = entry.element ? `${entry.element.tagName.toLowerCase()}${entry.element.className ? "." + String(entry.element.className).split(" ")[0] : ""}` : null;
    }
  }).observe({ type: "largest-contentful-paint", buffered: true });
  new PerformanceObserver((list) => {
    for (const entry of list.getEntries()) {
      if (!entry.hadRecentInput) window.__vitals.shifts.push({ at: entry.startTime, value: entry.value });
    }
  }).observe({ type: "layout-shift", buffered: true });
};

/** CLS as the worst session window (gap < 1 s, window <= 5 s), the definition web.dev uses. */
function cls(shifts) {
  let best = 0, windowSum = 0, windowStart = 0, last = 0;
  for (const shift of shifts) {
    if (windowSum === 0 || shift.at - last > 1000 || shift.at - windowStart > 5000) {
      windowSum = 0;
      windowStart = shift.at;
    }
    windowSum += shift.value;
    last = shift.at;
    best = Math.max(best, windowSum);
  }
  return best;
}

const median = (values) => {
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
};
const round = (value, digits = 0) => (value === null ? null : Number(value.toFixed(digits)));

async function waitForServer(url, timeoutMs = 60_000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      if ((await fetch(url)).ok) return;
    } catch { /* not up yet */ }
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  throw new Error(`Server did not start at ${url}`);
}

const nextBin = require.resolve("next/dist/bin/next", { paths: [root] });
const server = spawn(process.execPath, [nextBin, "start", "-p", String(port)], {
  cwd: root,
  stdio: ["ignore", "ignore", "inherit"],
  env: { ...process.env, STOREFRONT_CATALOG_SOURCE: "fixture" },
});
const stop = () => { if (!server.killed) server.kill(); };
process.on("exit", stop);
process.on("SIGINT", () => { stop(); process.exit(130); });

try {
  const base = `http://127.0.0.1:${port}`;
  await waitForServer(base);
  const browser = await chromium.launch();
  const report = {
    measuredAt: new Date().toISOString(),
    kind: "lab (synthetic), not field data; INP is not measured",
    build: "next start (production build)",
    catalog: "fixture (STOREFRONT_CATALOG_SOURCE=fixture, 10 demo products, local images, no API, no CDN)",
    machine: { cpu: os.cpus()[0]?.model, cores: os.cpus().length, memoryGb: Math.round(os.totalmem() / 2 ** 30), platform: `${os.platform()} ${os.release()}` },
    browser: `Chromium ${browser.version()}`,
    runsPerPage: runs,
    targets: { lcpMs: 2500, cls: 0.1 },
    results: [],
  };

  for (const profile of profiles) {
    for (const route of pages) {
      const samples = [];
      for (let run = 0; run < runs; run += 1) {
        const context = await browser.newContext(profile.context);
        const page = await context.newPage();
        await page.addInitScript(initScript);
        const cdp = await context.newCDPSession(page);
        if (profile.network) await cdp.send("Network.emulateNetworkConditions", profile.network);
        if (profile.cpuSlowdown > 1) await cdp.send("Emulation.setCPUThrottlingRate", { rate: profile.cpuSlowdown });
        await page.goto(`${base}${route}`, { waitUntil: "load", timeout: 120_000 });
        // Let late images and hydration settle; LCP/CLS are final once the page is quiet.
        await page.waitForTimeout(3000);
        const vitals = await page.evaluate(() => window.__vitals);
        samples.push({ lcpMs: vitals.lcp, lcpElement: vitals.lcpElement, cls: cls(vitals.shifts), shifts: vitals.shifts.length });
        await context.close();
      }
      const lcps = samples.map((s) => s.lcpMs).filter((v) => v !== null);
      const clsValues = samples.map((s) => s.cls);
      report.results.push({
        profile: profile.name,
        profileDescription: profile.description,
        page: route,
        lcpMs: { median: lcps.length ? round(median(lcps)) : null, max: lcps.length ? round(Math.max(...lcps)) : null, samples: lcps.map((v) => round(v)) },
        lcpElement: samples.find((s) => s.lcpElement)?.lcpElement ?? null,
        cls: { median: round(median(clsValues), 4), max: round(Math.max(...clsValues), 4), samples: clsValues.map((v) => round(v, 4)) },
        lcpWithinTarget: lcps.length ? median(lcps) <= 2500 : null,
        clsWithinTarget: median(clsValues) <= 0.1,
      });
      const last = report.results.at(-1);
      console.log(`${profile.name.padEnd(20)} ${route.padEnd(28)} LCP median ${String(last.lcpMs.median).padStart(5)} ms  CLS median ${last.cls.median}`);
    }
  }
  await browser.close();

  const out = path.join(root, "test-results", "web-vitals.json");
  await mkdir(path.dirname(out), { recursive: true });
  await writeFile(out, `${JSON.stringify(report, null, 2)}\n`);
  console.log(`Report written to ${path.relative(process.cwd(), out)}`);
} finally {
  stop();
}
