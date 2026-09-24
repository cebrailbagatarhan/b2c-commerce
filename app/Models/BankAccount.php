<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class BankAccount extends Model
{
    protected $fillable = ['banka_adi', 'hesap_adi', 'iban', 'sube', 'aktif'];

    protected function casts(): array
    {
        return ['aktif' => 'boolean'];
    }
}
