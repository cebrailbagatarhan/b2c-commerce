<?php

namespace Tests\Feature;

use App\Contracts\Erp\CatalogGateway;
use App\Data\Erp\StorefrontProductSnapshot;
use App\Models\StorefrontProduct;
use App\Services\Commerce\StorefrontCatalogSyncService;
use DateTimeInterface;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

class StorefrontCatalogSyncServiceTest extends TestCase
{
    use RefreshDatabase;

    public function test_sync_is_idempotent_and_preserves_b2c_owned_merchandising_fields(): void
    {
        $gateway = new FakeCatalogGateway([
            $this->snapshot(
                name: 'İlk Ürün Adı',
                description: 'ERP ilk açıklama',
                publicPrice: '100.00',
                stockQuantity: '8.000',
                externalVersion: 'v1',
            ),
        ]);

        $service = new StorefrontCatalogSyncService($gateway);
        $first = $service->sync();

        $this->assertSame(1, $first->created);
        $this->assertSame(0, $first->updated);

        $product = StorefrontProduct::query()->where('erp_stock_code', 'STK-001')->firstOrFail();
        $this->assertFalse($product->is_published);
        $this->assertSame('100.00', $product->public_price);

        $product->update([
            'slug' => 'b2c-ozel-slug',
            'description' => 'B2C zengin ürün açıklaması',
            'is_published' => true,
        ]);

        $gateway->snapshots = [
            $this->snapshot(
                name: 'Netsis Yeni Ürün Adı',
                description: 'ERP yeni açıklama',
                publicPrice: '125.50',
                stockQuantity: '4.000',
                externalVersion: 'v2',
            ),
        ];

        $second = $service->sync();

        $this->assertSame(0, $second->created);
        $this->assertSame(1, $second->updated);
        $this->assertSame(1, StorefrontProduct::count());

        $product->refresh();
        $this->assertSame('Netsis Yeni Ürün Adı', $product->name);
        $this->assertSame('125.50', $product->public_price);
        $this->assertSame('4.000', $product->stock_quantity);
        $this->assertSame('b2c-ozel-slug', $product->slug);
        $this->assertSame('B2C zengin ürün açıklaması', $product->description);
        $this->assertTrue($product->is_published);

        $third = $service->sync();

        $this->assertSame(0, $third->updated);
        $this->assertSame(1, $third->unchanged);
        $this->assertSame(1, StorefrontProduct::count());
    }

    private function snapshot(
        string $name,
        ?string $description,
        ?string $publicPrice,
        string $stockQuantity,
        string $externalVersion,
    ): StorefrontProductSnapshot {
        return new StorefrontProductSnapshot(
            stockCode: 'STK-001',
            name: $name,
            unit: 'AD',
            description: $description,
            brand: '29 Harf Test',
            barcode: '8690000000001',
            vatRate: '20.00',
            publicPrice: $publicPrice,
            compareAtPrice: null,
            stockQuantity: $stockQuantity,
            active: true,
            externalVersion: $externalVersion,
        );
    }
}

final class FakeCatalogGateway implements CatalogGateway
{
    /**
     * @param list<StorefrontProductSnapshot> $snapshots
     */
    public function __construct(
        public array $snapshots,
    ) {}

    public function configured(): bool
    {
        return true;
    }

    public function source(): string
    {
        return 'fake-netsis';
    }

    public function products(?DateTimeInterface $changedSince = null): iterable
    {
        yield from $this->snapshots;
    }
}
