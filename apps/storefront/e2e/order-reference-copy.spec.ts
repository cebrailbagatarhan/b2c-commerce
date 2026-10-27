import { expect, test, type Page } from "@playwright/test";

// The order detail API is mocked: no customer account, real order or payment is needed.
async function openOrder(page: Page) {
  await page.route("**/api/account/orders/ord_test", (route) =>
    route.fulfill({
      json: {
        order: {
          orderKey: "ord_test",
          createdAt: "2026-10-01T10:00:00Z",
          status: "PAID",
          fulfilmentStatus: "PREPARING",
          grandTotal: 199.9,
        },
        lines: [],
        shipments: [],
        tracking: [],
        events: [],
        cancellationAllowed: false,
      },
    }),
  );
  await page.goto("/hesabim/siparis/ord_test");
  await expect(page.getByRole("heading", { name: "ord_test" })).toBeVisible();
}

test("customer can copy their order reference without changing the order", async ({ page }) => {
  await page.context().grantPermissions(["clipboard-read", "clipboard-write"]);
  await openOrder(page);

  await page.getByRole("button", { name: "Sipariş numarasını kopyala" }).click();
  await expect(page.getByTestId("order-copy-status")).toHaveText("Sipariş numarası kopyalandı.");
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe("ord_test");
});

test("clipboard failure provides an accessible manual-copy fallback", async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: async () => { throw new Error("Clipboard blocked"); } },
    });
  });
  await openOrder(page);

  await page.getByRole("button", { name: "Sipariş numarasını kopyala" }).click();
  await expect(page.getByTestId("order-copy-status")).toContainText("seçerek kopyalayabilirsin");
  await expect(page.getByRole("heading", { name: "ord_test" })).toBeVisible();
});
