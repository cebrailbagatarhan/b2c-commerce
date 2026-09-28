package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class BillingProfileTests {
    @Test void validatesRequiredFieldsAndClearsUnusedCorporateData() {
        assertThat(BillingProfile.validate(null)).isEqualTo(BillingProfile.individual());
        assertThat(BillingProfile.validate(new BillingProfile("INDIVIDUAL", "old company", "old office", null)).companyName()).isNull();
        assertThat(BillingProfile.validate(new BillingProfile("BUSINESS", " Test ", " Office ", "0123456789")).taxId()).isEqualTo("0123456789");
        for (var invalid : java.util.List.of(
            new BillingProfile("OTHER", null, null, null),
            new BillingProfile("BUSINESS", "Firm", null, "1234567890"),
            new BillingProfile("BUSINESS", "Firm", "Office", "12x4567890"),
            new BillingProfile("INDIVIDUAL", null, null, "1234567890"),
            new BillingProfile("BUSINESS", "x".repeat(201), "Office", "1234567890"),
            new BillingProfile("BUSINESS", "Firm\nControl", "Office", "1234567890")
        )) assertThatThrownBy(() -> BillingProfile.validate(invalid)).isInstanceOf(com.harf29.commerce.checkout.CheckoutException.class);
    }
}
