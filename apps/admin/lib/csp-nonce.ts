/**
 * The nonce of the current document's CSP, read from a script element the server stamped with it
 * (browsers hide the attribute but keep the `nonce` property). "" when no policy/nonce is in place.
 * Browser only.
 */
export function readCspNonce(): string {
  if (typeof document === "undefined") return "";
  const script = document.querySelector<HTMLScriptElement>("script[nonce]");
  return script?.nonce ?? "";
}
