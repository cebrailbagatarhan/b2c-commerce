"use client";

import { useEffect } from "react";
import {
  BEACON_PATH, buildBatch, deviceClass, makeSample, privacyOptOut, routeTemplate, shouldSample,
  type VitalSample,
} from "@/lib/web-vitals-report";

/**
 * Field web vitals (N20): LCP, INP, CLS, TTFB and FCP from the web-vitals package, sampled once per
 * page load and sent with navigator.sendBeacon when the page is hidden. Renders nothing. The sample
 * rate comes from the server (STOREFRONT_VITALS_SAMPLE_RATE) so it can change without a rebuild.
 *
 * LCP, FCP and TTFB describe the landing page, so they use the route of the first load. INP and CLS
 * accumulate over the page lifetime (client-side navigations included) and use the route at the time
 * the page is hidden; they are therefore best-effort for multi-page sessions.
 */
export function WebVitalsReporter({ sampleRate }: { sampleRate: number }) {
  useEffect(() => {
    if (!shouldSample(sampleRate, Math.random) || privacyOptOut(navigator as Navigator & { globalPrivacyControl?: boolean })) return;

    const landingRoute = routeTemplate(window.location.pathname);
    const pending: VitalSample[] = [];
    let stopped = false;

    function flush() {
      if (pending.length === 0) return;
      const batch = buildBatch(deviceClass(window.innerWidth), pending.splice(0, pending.length));
      if (!batch) return;
      const body = JSON.stringify(batch);
      let queued = false;
      try {
        queued = navigator.sendBeacon(BEACON_PATH, new Blob([body], { type: "application/json" }));
      } catch {
        queued = false;
      }
      if (!queued) {
        // Fire-and-forget fallback; the response is ignored and failures are not retried.
        void fetch(BEACON_PATH, { method: "POST", body, keepalive: true, headers: { "content-type": "application/json" } }).catch(() => undefined);
      }
    }

    function onHidden() {
      if (document.visibilityState === "hidden") flush();
    }

    function collect(metric: { name: string; value: number; rating: string; navigationType?: string }) {
      const landing = metric.name === "LCP" || metric.name === "FCP" || metric.name === "TTFB";
      const route = landing && metric.navigationType !== "back-forward-cache" ? landingRoute : routeTemplate(window.location.pathname);
      const sample = makeSample(metric, route);
      if (!sample) return;
      pending.push(sample);
      if (document.visibilityState === "hidden") flush();
    }

    document.addEventListener("visibilitychange", onHidden);
    window.addEventListener("pagehide", flush);

    // Loaded after hydration so measurement never competes with the first render.
    void import("web-vitals").then(({ onCLS, onFCP, onINP, onLCP, onTTFB }) => {
      if (stopped) return;
      onTTFB(collect);
      onFCP(collect);
      onLCP(collect);
      onCLS(collect);
      onINP(collect);
    }).catch(() => undefined);

    return () => {
      stopped = true;
      document.removeEventListener("visibilitychange", onHidden);
      window.removeEventListener("pagehide", flush);
      flush();
    };
  }, [sampleRate]);

  return null;
}
