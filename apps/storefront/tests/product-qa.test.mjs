import { test } from "node:test";
import assert from "node:assert/strict";
import { askerLabel, maskName, newRequestId, normalizeQuestion, statusLabel, validateQuestion } from "../lib/product-qa-rules.ts";

test("names are masked to an initial and a last-name initial", () => {
  assert.equal(maskName("Ayşe Yılmaz"), "A*** Y.");
  assert.equal(maskName("  mehmet   ali  kaya "), "M*** K.");
  assert.equal(maskName("İlker"), "İ***");
  assert.equal(maskName("Bob"), "B***");
});

test("unknown or unusable names fall back to Müşteri", () => {
  for (const value of [null, undefined, "", "   ", "123 456", "@@@"]) {
    assert.equal(maskName(value), "Müşteri", JSON.stringify(value));
  }
});

test("asker label never shows a full name, e-mail or number", () => {
  assert.equal(askerLabel("A*** Y."), "A*** Y.");
  assert.equal(askerLabel("B***"), "B***");
  assert.equal(askerLabel("Müşteri"), "Müşteri");
  assert.equal(askerLabel("Ayşe Yılmaz"), "A*** Y.");
  assert.equal(askerLabel("ayse@example.test"), "Müşteri");
  assert.equal(askerLabel("0555 000 00 00"), "Müşteri");
  assert.equal(askerLabel(null), "Müşteri");
});

test("question text accepts a normal question", () => {
  assert.equal(validateQuestion("Bu ürünün garanti süresi kaç yıl ve fatura geliyor mu?"), null);
  assert.equal(validateQuestion("Ölçüleri 120x200 cm mi, kutu içinden ne çıkıyor?"), null);
});

test("question text is rejected for length, links, e-mail and phone numbers", () => {
  assert.match(validateQuestion("Kısa soru"), /en az 10/);
  assert.match(validateQuestion("x".repeat(1001)), /en fazla 1000/);
  assert.match(validateQuestion("Detaylar https://example.test/urun adresinde var mı acaba"), /web adresi/);
  assert.match(validateQuestion("Detaylar www.ornek-site.com üzerinde var mı acaba"), /web adresi/);
  assert.match(validateQuestion("Bana ayse@example.test adresinden yazar mısınız"), /e-posta/);
  assert.match(validateQuestion("Beni 0555 123 45 67 numarasından arayın lütfen"), /telefon/);
  assert.match(validateQuestion("+90 (555) 123-45-67 numarasını arayın lütfen"), /telefon/);
  assert.match(validateQuestion("!!!! ???? 12345 ....."), /açık bir cümle/);
});

test("whitespace and control characters are normalised before checks", () => {
  assert.equal(normalizeQuestion("  a\u0000  b\n\n c  "), "a b c");
  assert.match(validateQuestion("kısa\n\n\n\n\n\n\n\n\n\nsoru"), /en az 10/);
});

test("request ids match the backend format and are unique", () => {
  const a = newRequestId();
  const b = newRequestId();
  assert.match(a, /^[A-Za-z0-9_-]{8,64}$/);
  assert.notEqual(a, b);
});

test("status labels are Turkish and distinct", () => {
  const labels = ["PENDING", "PUBLISHED", "REJECTED", "HIDDEN"].map(statusLabel);
  assert.equal(new Set(labels).size, 4);
  assert.equal(statusLabel("PENDING"), "İnceleniyor");
});
