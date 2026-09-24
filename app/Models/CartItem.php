<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class CartItem extends Model
{
    protected $fillable = ['user_id', 'product_id', 'adet', 'secili'];

    protected function casts(): array
    {
        return [
            'adet' => 'decimal:2',
            'secili' => 'boolean',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    public function product(): BelongsTo
    {
        return $this->belongsTo(Product::class);
    }

    public function getSatirToplamAttribute(): float
    {
        return round((float) $this->adet * (float) $this->product->fiyat1, 2);
    }
}
