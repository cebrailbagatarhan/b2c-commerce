import { test } from "node:test";
import assert from "node:assert/strict";
import {
  IMPORT_PREVIEW_PAGE_SIZE,
  filterImportLines,
  paginateImportLines,
  summarizeImportLines,
} from "../lib/catalog-import.ts";

function makeLine(row, action, skuCode, name, errors = []) {
  return {
    row,
    action,
    input: {
      skuCode,
      barcode: `869${String(row).padStart(10, "0")}`,
      publicPrice: "100.00",
      stockQuantity: "5",
      vatRate: "20",
      name,
      slug: `urun-${row}`,
      categorySlug: "kirtasiye",
      brandName: "Örnek Marka",
      description: "",
      saleUnit: "ADET",
      packageQuantity: "1",
    },
    before: {},
    after: { publicPrice: "100.00" },
    errors,
  };
}

const sampleLines = [
  makeLine(2, "CREATE", "SKU-001", "Çizgili Defter", []),
  makeLine(3, "UPDATE", "SKU-002", "İnce Uçlu Kalem", []),
  makeLine(4, "CREATE", "SKU-003", "Şeffaf Dosya", ["Kategori bulunamadı."]),
];

test("summarizeImportLines counts create, update and error lines", () => {
  assert.deepEqual(summarizeImportLines(sampleLines), {
    total: 3,
    createCount: 2,
    updateCount: 1,
    errorCount: 1,
  });
});

test("filterImportLines filters by status mode and Turkish accent-insensitive search", () => {
  assert.deepEqual(filterImportLines(sampleLines, "errors", "").map((l) => l.row), [4]);
  assert.deepEqual(filterImportLines(sampleLines, "create", "").map((l) => l.row), [2, 4]);
  assert.deepEqual(filterImportLines(sampleLines, "update", "").map((l) => l.row), [3]);
  assert.deepEqual(filterImportLines(sampleLines, "all", "cizgili").map((l) => l.row), [2]);
  assert.deepEqual(filterImportLines(sampleLines, "all", "ince uclu").map((l) => l.row), [3]);
  assert.deepEqual(filterImportLines(sampleLines, "all", "kategori bulunamadi").map((l) => l.row), [4]);
});

test("paginateImportLines slices rows into pages of 50 and clamps out-of-range page index", () => {
  const many = Array.from({ length: 120 }, (_, i) => makeLine(i + 2, "CREATE", `SKU-${i + 1}`, `Ürün ${i + 1}`));
  const first = paginateImportLines(many, 0);
  assert.equal(first.page, 0);
  assert.equal(first.totalPages, 3);
  assert.equal(first.totalItems, 120);
  assert.equal(first.items.length, IMPORT_PREVIEW_PAGE_SIZE);
  assert.equal(first.items[0].row, 2);
  assert.equal(first.items[49].row, 51);

  const last = paginateImportLines(many, 99);
  assert.equal(last.page, 2);
  assert.equal(last.items.length, 20);
  assert.equal(last.items[0].row, 102);
  assert.equal(last.items[19].row, 121);
});
