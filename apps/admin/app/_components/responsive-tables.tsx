"use client";

import { useEffect } from "react";
import "../responsive-tables.css";

/**
 * One responsive pattern for every admin list table (8. tur). Below 640px (see globals.css) a table marked
 * `data-stack` is drawn as stacked "card rows": each body cell shows its column header from `data-label`.
 * This component marks the tables and copies the header text into `data-label`; without JS the tables simply
 * keep scrolling inside their focusable `.table-wrap`. While stacked, explicit table roles keep the table
 * semantics for assistive technology (browsers may drop them when `display` is changed).
 * Opt out with `data-no-stack` (print tables, histograms).
 */
const NARROW = "(max-width: 640px)";
const SKIP = ".wh-print-table, .vitals-table, [data-no-stack]";

function enhance(table: HTMLTableElement, narrow: boolean) {
  if (table.matches(SKIP)) return;
  const headRow = table.tHead?.rows[0];
  if (!headRow) return;
  const headers: string[] = [];
  for (const cell of Array.from(headRow.cells)) {
    const text = (cell.textContent ?? "").replace(/\s+/g, " ").trim();
    // A header with neither text nor a control (the action column) still needs a name for screen readers.
    if (!text && !cell.querySelector("input, select, button") && !cell.querySelector(".table-stack-sr")) {
      const hidden = document.createElement("span");
      hidden.className = "table-stack-sr";
      hidden.textContent = "İşlem";
      cell.appendChild(hidden);
    }
    for (let i = 0; i < Math.max(1, cell.colSpan); i++) headers.push(text);
  }
  if (table.dataset.stack === undefined) table.dataset.stack = "";
  for (const body of Array.from(table.tBodies)) {
    for (const row of Array.from(body.rows)) {
      let index = 0;
      for (const cell of Array.from(row.cells)) {
        const label = cell.colSpan > 1 ? "" : headers[index] ?? "";
        if (cell.dataset.label !== label) cell.dataset.label = label;
        index += Math.max(1, cell.colSpan);
      }
    }
  }
  const roles: [Element, string][] = [[table, "table"]];
  for (const el of Array.from(table.querySelectorAll("thead, tbody, tfoot"))) roles.push([el, "rowgroup"]);
  for (const el of Array.from(table.querySelectorAll("tr"))) roles.push([el, "row"]);
  for (const el of Array.from(table.querySelectorAll("th"))) roles.push([el, el.closest("thead") ? "columnheader" : "rowheader"]);
  for (const el of Array.from(table.querySelectorAll("td"))) roles.push([el, "cell"]);
  for (const [el, role] of roles) {
    if (narrow) {
      if (el.getAttribute("role") !== role) el.setAttribute("role", role);
    } else if (el.getAttribute("role") === role) {
      el.removeAttribute("role");
    }
  }
}

export function ResponsiveTables() {
  useEffect(() => {
    const media = window.matchMedia(NARROW);
    let frame = 0;
    const run = () => {
      frame = 0;
      document.querySelectorAll<HTMLTableElement>("table").forEach((table) => enhance(table, media.matches));
    };
    const schedule = () => { if (!frame) frame = requestAnimationFrame(run); };
    const observer = new MutationObserver(schedule);
    observer.observe(document.body, { childList: true, subtree: true });
    media.addEventListener("change", schedule);
    run();
    return () => { observer.disconnect(); media.removeEventListener("change", schedule); if (frame) cancelAnimationFrame(frame); };
  }, []);
  return null;
}
