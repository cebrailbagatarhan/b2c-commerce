// The enrolment QR must carry the exact otpauth URI. Encode with the component's options, decode with an
// independent decoder (zxing-wasm / ZXing-C++), and check the Key URI Format fields an authenticator app reads.
import assert from "node:assert/strict";
import test from "node:test";
import bwipjs from "bwip-js";
import { PNG } from "pngjs";
import { readBarcodes } from "zxing-wasm/reader";
import { DEFAULT_BRAND_NAME } from "@29harf/ui/brand";
import { groupSecret, qrOptions } from "../lib/two-factor-qr.ts";

const SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
const ISSUER = encodeURIComponent(DEFAULT_BRAND_NAME);
const URI = `otpauth://totp/${ISSUER}:ayse%2Btest%40example.test?secret=${SECRET}&issuer=${ISSUER}&algorithm=SHA1&digits=6&period=30`;

test("the enrolment QR code decodes to the original otpauth URI", async () => {
  const png = await bwipjs.toBuffer(qrOptions(URI));
  const image = PNG.sync.read(png);
  const results = await readBarcodes(
    { data: new Uint8ClampedArray(image.data), width: image.width, height: image.height, colorSpace: "srgb" },
    { tryHarder: true, maxNumberOfSymbols: 1 },
  );
  assert.equal(results.length, 1);
  assert.equal(results[0].format, "QRCode");
  assert.equal(results[0].text, URI);
  const parsed = new URL(results[0].text);
  assert.equal(parsed.protocol, "otpauth:");
  assert.equal(parsed.host, "totp");
  assert.equal(parsed.searchParams.get("secret"), SECRET);
  assert.equal(parsed.searchParams.get("issuer"), DEFAULT_BRAND_NAME);
});

test("the manual-entry key is grouped by four", () => {
  assert.equal(groupSecret(SECRET), "GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ");
  assert.equal(groupSecret(SECRET).replace(/ /g, ""), SECRET);
});
