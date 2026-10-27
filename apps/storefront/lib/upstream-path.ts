/**
 * Builds the path suffix a catch-all BFF route forwards to the commerce API.
 *
 * Next.js hands catch-all params to the route DECODED, so a request such as
 * `/api/..%2f..%2factuator/health` arrives as the single segment `../../actuator/health`. Joined into a
 * URL without encoding, the WHATWG URL parser resolves the dot segments and the BFF would proxy a path
 * outside the intended `/api/...` prefix. Every segment is therefore rejected when it is empty, a dot
 * segment, or carries a path separator / control character, and the rest is percent-encoded.
 *
 * @returns `/a/b` (empty string for no segments) or `null` when the request must be refused.
 */
export function upstreamPathSuffix(segments: readonly string[] | undefined): string | null {
  if (!segments || segments.length === 0) return "";
  const encoded: string[] = [];
  for (const segment of segments) {
    if (segment === "" || segment === "." || segment === "..") return null;
    if (/[\\/\u0000-\u001f\u007f]/.test(segment)) return null;
    encoded.push(encodeURIComponent(segment));
  }
  return `/${encoded.join("/")}`;
}

/**
 * Staff and machine-to-machine API areas that must only be reachable through the admin panel's own
 * origin (or, for the operations token API, an internal caller), never through the public storefront
 * proxy. Without this the storefront domain would expose the staff login and the whole staff API to
 * anyone, bypassing whatever network controls protect the admin panel.
 */
const STAFF_ONLY_AREAS = new Set(["admin", "operations"]);

export function isStaffOnlyApiPath(segments: readonly string[] | undefined): boolean {
  if (!segments || segments.length < 2) return false;
  return segments[0].toLowerCase() === "v1" && STAFF_ONLY_AREAS.has(segments[1].toLowerCase());
}
