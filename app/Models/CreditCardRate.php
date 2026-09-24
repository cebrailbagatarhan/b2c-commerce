<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class CreditCardRate extends Model
{
    protected $fillable = [
        'banka', 'taksit_2', 'taksit_3', 'taksit_4', 'taksit_5',
        'taksit_6', 'taksit_7', 'taksit_8', 'taksit_9',
    ];
}
