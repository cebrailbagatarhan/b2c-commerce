import { brandMarkDataUri } from "@29harf/ui/brand-mark";

// Organization logo for JSON-LD: the supplied brand mark bytes, served as a real image URL.
// The data URI is labeled PNG but holds JPEG bytes, so the type comes from the magic number.
const bytes = Buffer.from(brandMarkDataUri.slice(brandMarkDataUri.indexOf(",") + 1), "base64");
const contentType = bytes[0] === 0x89 && bytes[1] === 0x50 ? "image/png" : "image/jpeg";

export function GET() {
  return new Response(new Uint8Array(bytes), {
    headers: { "Content-Type": contentType, "Cache-Control": "public, max-age=86400" },
  });
}
