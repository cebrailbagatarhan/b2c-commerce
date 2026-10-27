import { test } from "node:test";
import assert from "node:assert/strict";
import { filterHelpFaqs, HELP_FAQS } from "../lib/help-faq.ts";

test("empty and whitespace queries show every FAQ without mutating the source", () => {
  assert.deepEqual(filterHelpFaqs(HELP_FAQS, "  "), HELP_FAQS);
  assert.notEqual(filterHelpFaqs(HELP_FAQS, ""), HELP_FAQS);
});

test("Turkish dotted and dotless i, accents and case are ignored", () => {
  assert.equal(filterHelpFaqs(HELP_FAQS, "SIPARIS TAKIBI")[0]?.question, "Sipariş takibi nasıl yapılır?");
  assert.equal(filterHelpFaqs(HELP_FAQS, "ÜRÜN")[0]?.question, "Ürün nasıl aranır?");
});

test("searches both question and answer", () => {
  assert.equal(filterHelpFaqs(HELP_FAQS, "çerezlerini")[0]?.question, "Sepet kaybolur mu?");
  assert.equal(filterHelpFaqs(HELP_FAQS, "marka")[0]?.question, "Ürün nasıl aranır?");
});

test("multiple terms must all match the same FAQ", () => {
  assert.equal(filterHelpFaqs(HELP_FAQS, "sepet tarayıcı").length, 1);
  assert.equal(filterHelpFaqs(HELP_FAQS, "sepet favoriler").length, 0);
});

test("unknown queries return an empty result", () => {
  assert.deepEqual(filterHelpFaqs(HELP_FAQS, "xyz-no-match"), []);
});
