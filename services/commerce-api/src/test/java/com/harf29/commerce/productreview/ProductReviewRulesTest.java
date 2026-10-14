package com.harf29.commerce.productreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProductReviewRulesTest {
    @Test
    void averageIsRoundedHalfUpToOneDecimal() {
        assertThat(ProductReviewRules.average(9, 4)).isEqualByComparingTo(new BigDecimal("2.3"));
        assertThat(ProductReviewRules.average(13, 3)).isEqualByComparingTo(new BigDecimal("4.3"));
        assertThat(ProductReviewRules.average(14, 3)).isEqualByComparingTo(new BigDecimal("4.7"));
        assertThat(ProductReviewRules.average(9, 2)).isEqualByComparingTo(new BigDecimal("4.5"));
        assertThat(ProductReviewRules.average(5, 1)).hasToString("5.0");
        assertThat(ProductReviewRules.average(0, 0)).isNull();
    }

    @Test
    void ratingMustBeOneToFive() {
        for (int ok = 1; ok <= 5; ok++) assertThat(ProductReviewRules.rating(ok)).isEqualTo(ok);
        for (Integer bad : new Integer[] {null, 0, 6, -1}) {
            assertThatThrownBy(() -> ProductReviewRules.rating(bad)).isInstanceOf(ProductReviewException.class);
        }
    }

    @Test
    void textIsOptionalButFiltered() {
        assertThat(ProductReviewRules.title("  ")).isNull();
        assertThat(ProductReviewRules.body(null)).isNull();
        assertThat(ProductReviewRules.body("Gayet iyi bir ürün,   tavsiye ederim.")).isEqualTo("Gayet iyi bir ürün, tavsiye ederim.");
        for (String bad : new String[] {
            "Kısa", "Detay https://example.test adresinde yazıyor", "Yazın ayse@example.test adresine memnunum",
            "Arayın 0555 123 45 67 çok memnunum", "x".repeat(2001), "!!!! 1234 ????"}) {
            assertThatThrownBy(() -> ProductReviewRules.body(bad)).as(bad).isInstanceOf(ProductReviewException.class);
        }
        assertThatThrownBy(() -> ProductReviewRules.title("ab")).isInstanceOf(ProductReviewException.class);
        assertThatThrownBy(() -> ProductReviewRules.title("www.ornek.com")).isInstanceOf(ProductReviewException.class);
    }

    @Test
    void requestIdAndReasonAreValidated() {
        assertThat(ProductReviewRules.requestId(" rv-12345678 ")).isEqualTo("rv-12345678");
        assertThatThrownBy(() -> ProductReviewRules.requestId("kısa")).isInstanceOf(ProductReviewException.class);
        assertThatThrownBy(() -> ProductReviewRules.reason(" ", true)).isInstanceOf(ProductReviewException.class);
        assertThat(ProductReviewRules.reason(null, false)).isNull();
    }
}
