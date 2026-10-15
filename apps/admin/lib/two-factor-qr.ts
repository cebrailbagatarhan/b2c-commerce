// Options for the enrolment QR code. Shared by the component (SVG) and the unit test (PNG + independent decoder),
// so the test proves what the browser draws. Keep this file free of imports and of non-erasable TypeScript syntax.
export function qrOptions(text: string) {
  return {
    bcid: "qrcode",
    text,
    eclevel: "M",
    scale: 4,
    paddingwidth: 8,
    paddingheight: 8,
    backgroundcolor: "FFFFFF",
  };
}

/** Base32 secret in groups of four for manual entry. */
export function groupSecret(secret: string) {
  return secret.replace(/(.{4})/g, "$1 ").trim();
}
