<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class CariHareket extends Model
{
    protected $table = 'cari_hareketler';

    protected $fillable = [
        'user_id', 'tarih', 'belge_no', 'aciklama', 'tur', 'borc', 'alacak', 'bakiye',
    ];

    protected function casts(): array
    {
        return [
            'tarih' => 'date',
            'borc' => 'decimal:2',
            'alacak' => 'decimal:2',
            'bakiye' => 'decimal:2',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }
}
