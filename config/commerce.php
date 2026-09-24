<?php

return [
    'channel' => 'b2c',
    'currency' => 'TRY',

    /*
    |--------------------------------------------------------------------------
    | Public price contract
    |--------------------------------------------------------------------------
    |
    | Consumer-facing prices are expected to be tax-inclusive. The actual
    | Netsis price list / field must be explicitly configured before a sync
    | adapter is enabled.
    |
    */
    'public_price_includes_vat' => true,

    'catalog' => [
        'stale_after_minutes' => (int) env('COMMERCE_CATALOG_STALE_AFTER_MINUTES', 30),
    ],

    'netsis' => [
        'driver' => env('NETSIS_DRIVER', 'disabled'),
        'base_url' => env('NETSIS_BASE_URL'),
        'company' => env('NETSIS_COMPANY'),
        'branch' => env('NETSIS_BRANCH'),
        'warehouse' => env('NETSIS_WAREHOUSE'),
        'b2c_price_list' => env('NETSIS_B2C_PRICE_LIST'),
        'username' => env('NETSIS_USERNAME'),
        'password' => env('NETSIS_PASSWORD'),
        'timeout_seconds' => (int) env('NETSIS_TIMEOUT_SECONDS', 10),
    ],
];
