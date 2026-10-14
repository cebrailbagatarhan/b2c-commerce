package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SaleUnitTests {
    @Test void parsesKnownUnitsCaseInsensitivelyAndRejectsUnknown() {
        assertThat(SaleUnit.parse(" kutu ")).isEqualTo(SaleUnit.KUTU);
        assertThat(SaleUnit.parse("ADET")).isEqualTo(SaleUnit.ADET);
        for (String bad : new String[] {null, "", "  ", "DUZINE", "AD"})
            assertThatThrownBy(() -> SaleUnit.parse(bad)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    @Test void packageUnitsAcceptQuantityAboveOneWithThreeDecimals() {
        assertThat(SaleUnit.KUTU.packageQuantity(new BigDecimal("12"))).isEqualByComparingTo("12.000");
        assertThat(SaleUnit.PAKET.packageQuantity(new BigDecimal("0.5"))).isEqualByComparingTo("0.500");
        assertThat(SaleUnit.KOLI.packageQuantity(null)).isEqualByComparingTo("1");
    }

    @Test void nonPackageUnitsMustBeOne() {
        assertThat(SaleUnit.ADET.packageQuantity(null)).isEqualByComparingTo("1");
        assertThat(SaleUnit.KG.packageQuantity(new BigDecimal("1.000"))).isEqualByComparingTo("1");
        assertThatThrownBy(() -> SaleUnit.ADET.packageQuantity(new BigDecimal("12")))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getReason()).contains("KUTU"));
    }

    @Test void rejectsZeroNegativeOversizedAndOverPreciseQuantities() {
        for (String value : new String[] {"0", "-1", "100000000000", "12.0001"})
            assertThatThrownBy(() -> SaleUnit.KUTU.packageQuantity(new BigDecimal(value)))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    @Test void barcodeTriggerTextIsRecognisedThroughCauseChain() {
        var error = new RuntimeException("wrapper", new RuntimeException("ERROR: " + BarcodePackageGuard.TRIGGER_TEXT));
        assertThat(BarcodePackageGuard.isBarcodeConflict(error)).isTrue();
        assertThat(BarcodePackageGuard.isBarcodeConflict(new RuntimeException("other"))).isFalse();
    }
}
