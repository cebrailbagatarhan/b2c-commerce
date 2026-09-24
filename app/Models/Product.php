<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class Product extends Model
{
    protected $fillable = [
        'stok_kodu', 'stok_adi', 'aciklama', 'kategori1', 'kategori2', 'kategori3', 'kategori4',
        'marka', 'br1', 'br2', 'br3', 'pay2', 'payda2', 'pay3', 'payda3',
        'min_satis', 'max_satis', 'fiyat1', 'fiyat2', 'fiyat3', 'fiyat4', 'fiyat5',
        'alis_fiyat2', 'kdv_orani', 'barkod1', 'barkod2', 'barkod3',
        'artirim_miktari', 'indirim', 'indirim_turu', 'kampanya_id', 'durum',
        'yeni', 'yeni_alim', 'kampanya', 'gorsel', 'stok_miktari',
    ];

    protected function casts(): array
    {
        return [
            'fiyat1' => 'decimal:2',
            'fiyat2' => 'decimal:2',
            'fiyat3' => 'decimal:2',
            'fiyat4' => 'decimal:2',
            'fiyat5' => 'decimal:2',
            'kdv_orani' => 'decimal:2',
            'yeni' => 'boolean',
            'yeni_alim' => 'boolean',
            'artirim_miktari' => 'decimal:2',
        ];
    }

    public function getSatisFiyatiAttribute(): float
    {
        return (float) $this->fiyat1;
    }

    public function getKdvliFiyatAttribute(): float
    {
        return round((float) $this->fiyat1 * (1 + ((float) $this->kdv_orani / 100)), 2);
    }

    public function getGorselUrlAttribute(): string
    {
        if ($this->gorsel) {
            return asset($this->gorsel);
        }

        return 'https://placehold.co/400x400/e8eef5/1a3a5c?text='.urlencode(substr($this->stok_kodu, 0, 8));
    }

    public function scopeAktif($query)
    {
        return $query->where('durum', 1);
    }

    public function scopeKampanyali($query)
    {
        return $query->where('kampanya', 1);
    }

    public function scopeYeniUrun($query)
    {
        return $query->where('yeni', true);
    }

    public function scopeYeniAlim($query)
    {
        return $query->where('yeni_alim', true);
    }
}
