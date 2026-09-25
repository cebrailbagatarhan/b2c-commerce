package com.harf29.commerce.catalog.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogGatewayContractTests {
    @Test
    void fakeGatewayCarriesModeWatermarkAndCursorWithoutInventingSourceSemantics() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(),
            "W-11"
        );

        CatalogSyncPage page = gateway.fetch(new CatalogSyncRequest(
            CatalogSyncMode.DELTA,
            "W-10",
            null
        ));

        assertThat(gateway.configured()).isTrue();
        assertThat(gateway.source()).isEqualTo("fake-netsis");
        assertThat(gateway.lastRequest().mode()).isEqualTo(CatalogSyncMode.DELTA);
        assertThat(gateway.lastRequest().watermark()).isEqualTo("W-10");
        assertThat(page.watermark()).isEqualTo("W-11");
        assertThat(page.complete()).isTrue();
    }

    @Test
    void disabledGatewayFailsClosedInsteadOfReturningAnEmptySuccess() {
        DisabledCatalogGateway gateway = new DisabledCatalogGateway(
            "netsis",
            "Netsis disabled for contract test"
        );

        assertThat(gateway.configured()).isFalse();
        assertThatThrownBy(() -> gateway.fetch(new CatalogSyncRequest(CatalogSyncMode.FULL, null, null)))
            .isInstanceOf(CatalogSyncException.class)
            .hasMessageContaining("disabled");
    }

    @Test
    void incompletePageRequiresAContinuationCursor() {
        assertThatThrownBy(() -> new CatalogSyncPage(List.of(), null, null, false))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("nextCursor");
    }
}
