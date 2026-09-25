import { expect, test } from "@playwright/test";

function channel(value: number) {
  const normalized = value / 255;
  return normalized <= 0.04045 ? normalized / 12.92 : Math.pow((normalized + 0.055) / 1.055, 2.4);
}
function luminance(hex: string) {
  const clean = hex.replace("#", "");
  const values = [0, 2, 4].map((index) => parseInt(clean.slice(index, index + 2), 16));
  return 0.2126 * channel(values[0]) + 0.7152 * channel(values[1]) + 0.0722 * channel(values[2]);
}
function ratio(a: string, b: string) {
  const [bright, dark] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (bright + 0.05) / (dark + 0.05);
}

test("desktop gallery, modal keyboard and contrast", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto("/ui-kit");
  await expect(page.getByRole("heading", { name: /ürün keşfini hızlandıran/i })).toBeVisible();

  expect(ratio("#12352f", "#ffffff")).toBeGreaterThanOrEqual(4.5);
  expect(ratio("#c2410c", "#ffffff")).toBeGreaterThanOrEqual(4.5);
  expect(ratio("#667085", "#ffffff")).toBeGreaterThanOrEqual(4.5);

  await page.keyboard.press("Tab");
  const outline = await page.evaluate(() => getComputedStyle(document.activeElement as HTMLElement).outlineStyle);
  expect(outline).not.toBe("none");

  await page.getByRole("button", { name: "Modalı aç" }).first().focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("dialog", { name: "Sepete ekleme onayı" })).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog", { name: "Sepete ekleme onayı" })).not.toBeVisible();

  await page.screenshot({ path: "test-results/ui-kit-1440.png", fullPage: true });
});

test("mobile gallery and drawer keyboard", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/ui-kit");
  await expect(page.getByRole("button", { name: "Kategorileri aç" })).toBeVisible();
  await page.getByRole("button", { name: "Kategorileri aç" }).focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("dialog", { name: "Kategoriler" })).toBeVisible();
  await page.screenshot({ path: "test-results/ui-kit-390-drawer.png", fullPage: true });
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog", { name: "Kategoriler" })).not.toBeVisible();
  await page.screenshot({ path: "test-results/ui-kit-390.png", fullPage: true });
});
