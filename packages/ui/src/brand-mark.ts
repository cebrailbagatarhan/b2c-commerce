// Neutral placeholder mark: the brand initials on a rounded square. Replaced when the real logo is approved.
// Free of framework imports so route handlers and node --test can load it directly.

export const BRAND_MARK_COLOR = "#5140b8";
export const BRAND_MARK_TEXT_COLOR = "#ffffff";

function escapeXml(value: string): string {
  return value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

/** Font size inside the 64x64 viewBox: one or two letters get more room than three. */
export function brandMarkFontSize(initials: string): number {
  return Array.from(initials).length >= 3 ? 22 : 28;
}

/** Standalone SVG document (e.g. for the JSON-LD logo URL). `label` is the accessible name. */
export function brandMarkSvg(initials: string, label: string): string {
  const text = escapeXml(initials);
  const title = escapeXml(label);
  return `<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 64 64" role="img" aria-label="${title}">`
    + `<title>${title}</title>`
    + `<rect width="64" height="64" rx="14" fill="${BRAND_MARK_COLOR}"/>`
    + `<text x="32" y="32" dy=".35em" text-anchor="middle" font-family="Arial, Helvetica, sans-serif" font-size="${brandMarkFontSize(initials)}" font-weight="700" fill="${BRAND_MARK_TEXT_COLOR}">${text}</text>`
    + `</svg>`;
}
