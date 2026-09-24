<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class Catalog extends Model
{
    protected $fillable = ['baslik', 'dosya', 'kapak', 'aktif'];

    protected function casts(): array
    {
        return ['aktif' => 'boolean'];
    }
}
