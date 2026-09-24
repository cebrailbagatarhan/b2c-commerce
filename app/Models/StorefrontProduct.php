<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Builder;
use Illuminate\Database\Eloquent\Model;

class StorefrontProduct extends Model
{
    protected $fillable = [
        'erp_stock_code',
        'slug',
        'name',
        'description',
        'brand',
        'unit',
        'barcode',
        'vat_rate',
        'public_price',
        'compare_at_price',
        'stock_quantity',
        'is_active',
        'is_published',
        'published_at',
        'external_version',
        'sync_checksum',
        'erp_updated_at',
        'synced_at',
    ];

    protected function casts(): array
    {
        return [
            'vat_rate' => 'decimal:2',
            'public_price' => 'decimal:2',
            'compare_at_price' => 'decimal:2',
            'stock_quantity' => 'decimal:3',
            'is_active' => 'boolean',
            'is_published' => 'boolean',
            'published_at' => 'datetime',
            'erp_updated_at' => 'datetime',
            'synced_at' => 'datetime',
        ];
    }

    public function scopePubliclyVisible(Builder $query): Builder
    {
        return $query
            ->where('is_active', true)
            ->where('is_published', true);
    }

    public function scopeSellable(Builder $query): Builder
    {
        return $query
            ->publiclyVisible()
            ->whereNotNull('public_price')
            ->where('public_price', '>', 0)
            ->where('stock_quantity', '>', 0);
    }
}
