import { brand } from "@29harf/ui/brand";
import { brandMarkSvg } from "@29harf/ui/brand-mark";

// Organization logo for JSON-LD: the neutral placeholder mark (brand initials) as a real image URL.
const svg = brandMarkSvg(brand.initials, brand.name);

export function GET() {
  return new Response(svg, {
    headers: { "Content-Type": "image/svg+xml; charset=utf-8", "Cache-Control": "public, max-age=86400" },
  });
}
