<?php

namespace App\Services\Commerce;

use App\Contracts\Erp\CatalogGateway;
use App\Data\Commerce\CatalogSyncResult;
use App\Data\Erp\StorefrontProductSnapshot;
use App\Models\StorefrontProduct;
use DateTimeInterface;
use Illuminate\Support\Str;
use RuntimeException;
use UnexpectedValueException;

final class StorefrontCatalogSyncService
{
    public function __construct(
        private readonly CatalogGateway $gateway,
    ) {}

    public function sync(?DateTimeInterface $changedSince = null): CatalogSyncResult
    {
        if (! $this->gateway->configured()) {
            throw new RuntimeException(
                "Catalog source [{$this->gateway->source()}] is not configured.",
            );
        }

        $seen = 0;
        $created = 0;
        $updated = 0;
        $unchanged = 0;

        foreach ($this->gateway->products($changedSince) as $snapshot) {
            if (! $snapshot instanceof StorefrontProductSnapshot) {
                throw new UnexpectedValueException(
                    'Catalog gateway must yield StorefrontProductSnapshot instances.',
                );
            }

            $seen++;
            $checksum = $this->checksum($snapshot);

            $product = StorefrontProduct::query()
                ->where('erp_stock_code', $snapshot->stockCode)
                ->first();

            if ($product === null) {
                StorefrontProduct::create([
                    'erp_stock_code' => $snapshot->stockCode,
                    'slug' => $this->initialSlug($snapshot),
                    'name' => $snapshot->name,
                    'description' => $snapshot->description,
                    'brand' => $snapshot->brand,
                    'unit' => $snapshot->unit,
                    'barcode' => $snapshot->barcode,
                    'vat_rate' => $snapshot->vatRate,
                    'public_price' => $snapshot->publicPrice,
                    'compare_at_price' => $snapshot->compareAtPrice,
                    'stock_quantity' => $snapshot->stockQuantity,
                    'is_active' => $snapshot->active,
                    // New ERP products stay draft until B2C publication rules are satisfied.
                    'is_published' => false,
                    'external_version' => $snapshot->externalVersion,
                    'sync_checksum' => $checksum,
                    'erp_updated_at' => $snapshot->erpUpdatedAt,
                    'synced_at' => now(),
                ]);

                $created++;

                continue;
            }

            if (hash_equals((string) $product->sync_checksum, $checksum)) {
                $product->forceFill(['synced_at' => now()])->saveQuietly();
                $unchanged++;

                continue;
            }

            $product->fill([
                'name' => $snapshot->name,
                'brand' => $snapshot->brand,
                'unit' => $snapshot->unit,
                'barcode' => $snapshot->barcode,
                'vat_rate' => $snapshot->vatRate,
                'public_price' => $snapshot->publicPrice,
                'compare_at_price' => $snapshot->compareAtPrice,
                'stock_quantity' => $snapshot->stockQuantity,
                'is_active' => $snapshot->active,
                'external_version' => $snapshot->externalVersion,
                'sync_checksum' => $checksum,
                'erp_updated_at' => $snapshot->erpUpdatedAt,
                'synced_at' => now(),
            ])->save();

            // slug, description and is_published are B2C-owned merchandising fields.
            $updated++;
        }

        return new CatalogSyncResult(
            source: $this->gateway->source(),
            seen: $seen,
            created: $created,
            updated: $updated,
            unchanged: $unchanged,
        );
    }

    private function checksum(StorefrontProductSnapshot $snapshot): string
    {
        $payload = [
            'stock_code' => $snapshot->stockCode,
            'name' => $snapshot->name,
            'unit' => $snapshot->unit,
            'brand' => $snapshot->brand,
            'barcode' => $snapshot->barcode,
            'vat_rate' => $snapshot->vatRate,
            'public_price' => $snapshot->publicPrice,
            'compare_at_price' => $snapshot->compareAtPrice,
            'stock_quantity' => $snapshot->stockQuantity,
            'active' => $snapshot->active,
            'external_version' => $snapshot->externalVersion,
            'erp_updated_at' => $snapshot->erpUpdatedAt?->format(DATE_ATOM),
        ];

        return hash('sha256', json_encode(
            $payload,
            JSON_THROW_ON_ERROR | JSON_UNESCAPED_UNICODE | JSON_PRESERVE_ZERO_FRACTION,
        ));
    }

    private function initialSlug(StorefrontProductSnapshot $snapshot): string
    {
        $name = Str::slug($snapshot->name) ?: 'urun';
        $identity = substr(hash('sha256', $snapshot->stockCode), 0, 10);

        return "{$name}-{$identity}";
    }
}
