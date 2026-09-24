<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Order extends Model
{
    protected $fillable = [
        'siparis_no', 'user_id', 'toplam', 'kdv_toplam', 'genel_toplam', 'durum', 'not',
    ];

    protected function casts(): array
    {
        return [
            'toplam' => 'decimal:2',
            'kdv_toplam' => 'decimal:2',
            'genel_toplam' => 'decimal:2',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    public function items(): HasMany
    {
        return $this->hasMany(OrderItem::class);
    }
}
