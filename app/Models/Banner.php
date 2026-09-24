<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class Banner extends Model
{
    protected $fillable = ['baslik', 'gorsel', 'link', 'sira', 'aktif'];

    protected function casts(): array
    {
        return ['aktif' => 'boolean'];
    }
}
