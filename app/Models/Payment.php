<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class Payment extends Model
{
    protected $fillable = [
        'user_id', 'tarih', 'odeme_turu', 'aciklama', 'tutar', 'durum',
    ];

    protected function casts(): array
    {
        return [
            'tarih' => 'date',
            'tutar' => 'decimal:2',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }
}
