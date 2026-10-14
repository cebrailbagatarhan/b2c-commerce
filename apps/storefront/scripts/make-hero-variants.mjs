// Regenerates the mobile art-directed hero source used by CategoryPhoto (LCP image on the home page).
//   node scripts/make-hero-variants.mjs
// The mobile layout shows the hero full width x 220 px (about 1.87:1), so the mobile source is a
// 828x442 crop instead of the 1280x853 desktop image (828 = 2x a 412 px CSS width).
import path from "node:path";
import { fileURLToPath } from "node:url";
import sharp from "sharp";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const dir = path.join(root, "public/images/categories");
await sharp(path.join(dir, "home-desk.webp"))
  .resize(828, 442, { fit: "cover", position: "centre" })
  .webp({ quality: 72 })
  .toFile(path.join(dir, "home-desk-mobile-828.webp"));
console.log("home-desk-mobile-828.webp written");
