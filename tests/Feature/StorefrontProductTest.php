<?php

namespace Tests\Feature;

use App\Contracts\Erp\CatalogGateway;
use App\Models\StorefrontProduct;
use Illuminate\Foundation\Testing\RefreshDatabase;
use RuntimeException;
use Tests\TestCase;

class StorefrontProductTest extends TestCase
{
    use RefreshDatabase;

    public function test_public_scope_never_exposes_inactive_or_unpublished_products(): void
    {
        $this->product(['erp_stock_code' => 'PUBLIC-1', 'slug' => 'public-1']);
        $this->product([
            'erp_stock_code' => 'INACTIVE-1',
            'slug' => 'inactive-1',
            'is_active' => false,
        ]);
        $this->product([
            'erp_stock_code' => 'DRAFT-1',
            'slug' => 'draft-1',
            'is_published' => false,
        ]);

        $codes = StorefrontProduct::query()
            ->publiclyVisible()
            ->orderBy('erp_stock_code')
            ->pluck('erp_stock_code')
            ->all();

        $this->assertSame(['PUBLIC-1'], $codes);
    }

    public function test_sellable_scope_requires_positive_price_and_stock(): void
    {
        $this->product(['erp_stock_code' => 'SELLABLE-1', 'slug' => 'sellable-1']);
        $this->product([
            'erp_stock_code' => 'NO-STOCK-1',
            'slug' => 'no-stock-1',
            'stock_quantity' => '0.000',
        ]);
        $this->product([
            'erp_stock_code' => 'NO-PRICE-1',
            'slug' => 'no-price-1',
            'public_price' => null,
        ]);

        $codes = StorefrontProduct::query()
            ->sellable()
            ->orderBy('erp_stock_code')
            ->pluck('erp_stock_code')
            ->all();

        $this->assertSame(['SELLABLE-1'], $codes);
    }

    public function test_unconfigured_erp_gateway_fails_closed_instead_of_faking_success(): void
    {
        $gateway = app(CatalogGateway::class);

        $this->assertFalse($gateway->configured());
        $this->assertSame('disabled', $gateway->source());

        $this->expectException(RuntimeException::class);

        iterator_to_array($gateway->products());
    }

    private function product(array $overrides = []): StorefrontProduct
    {
        return StorefrontProduct::create(array_merge([
            'erp_stock_code' => 'DEFAULT-1',
            'slug' => 'default-1',
            'name' => 'Test Ürünü',
            'unit' => 'AD',
            'vat_rate' => '20.00',
            'public_price' => '149.90',
            'stock_quantity' => '10.000',
            'is_active' => true,
            'is_published' => true,
        ], $overrides));
    }
}
