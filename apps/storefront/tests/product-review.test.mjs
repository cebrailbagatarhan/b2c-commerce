import { test } from "node:test";
import assert from "node:assert/strict";
import {
  cardRatingLabel, distributionShare, formatAverage, newReviewRequestId, normalizeReviewText, reviewStatusLabel,
  starsLabel, validateReview,
} from "../lib/product-review-rules.ts";
import { ratingForSeo } from "../lib/product-review-data.ts";

const summary = (count, average) => ({ summary: { count, average, distribution: {} }, items: [], page: 0, size: 10, totalItems: count, hasMore: false });

test("rating is required and must be 1 to 5", () => {
  for (const bad of [0, 6, -1, 2.5, Number.NaN]) assert.ok(validateReview(bad, "", ""), String(bad));
  for (const ok of [1, 2, 3, 4, 5]) assert.equal(validateReview(ok, "", ""), null);
});

test("title and text are optional but filtered like questions", () => {
  assert.equal(validateReview(5, "Çok iyi", "Gayet memnun kaldım, tavsiye ederim."), null);
  assert.ok(validateReview(5, "ab", ""));
  assert.ok(validateReview(5, "", "Kısa"));
  assert.ok(validateReview(5, "", "Detaylar https://example.test adresinde yazıyor"));
  assert.ok(validateReview(5, "", "Bana ayse@example.test adresinden yazın, memnunum"));
  assert.ok(validateReview(5, "", "Beni 0555 123 45 67 numarasından arayın memnunum"));
  assert.ok(validateReview(5, "www.ornek.com", ""));
  assert.ok(validateReview(5, "", "x".repeat(2001)));
  assert.ok(validateReview(5, "", "!!!! 1234 ????"));
});

test("card label exists only for real counted reviews", () => {
  assert.equal(cardRatingLabel(null), null);
  assert.equal(cardRatingLabel(undefined), null);
  assert.equal(cardRatingLabel({ count: 0, average: 4.5 }), null);
  assert.equal(cardRatingLabel({ count: 3, average: null }), null);
  assert.equal(cardRatingLabel({ count: 12, average: 4.3 }), "4,3 (12)");
  assert.equal(cardRatingLabel({ count: 1, average: 5 }), "5,0 (1)");
});

test("seo rating requires count > 0 and a finite average", () => {
  assert.equal(ratingForSeo(null), null);
  assert.equal(ratingForSeo(summary(0, null)), null);
  assert.equal(ratingForSeo(summary(2, null)), null);
  assert.deepEqual(ratingForSeo(summary(2, 4.5)), { average: 4.5, count: 2 });
});

test("small helpers", () => {
  assert.equal(formatAverage(4.3), "4,3");
  assert.equal(starsLabel(4), "5 üzerinden 4 puan");
  assert.equal(normalizeReviewText("  a\u0000  b \n c "), "a b c");
  assert.equal(distributionShare(1, 4), 25);
  assert.equal(distributionShare(0, 4), 0);
  assert.equal(distributionShare(3, 0), 0);
  assert.equal(reviewStatusLabel("REJECTED"), "Yayımlanmadı");
  assert.match(newReviewRequestId(), /^r-[0-9a-f]{32}$/);
});
