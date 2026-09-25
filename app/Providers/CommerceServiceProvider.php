<?php

namespace App\Providers;

use App\Contracts\Erp\CatalogGateway;
use App\Services\Erp\UnavailableCatalogGateway;
use Illuminate\Support\ServiceProvider;

class CommerceServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        $this->app->singleton(CatalogGateway::class, function (): CatalogGateway {
            $driver = (string) config('commerce.netsis.driver', 'disabled');

            $reason = $driver === 'disabled'
                ? 'Netsis catalog integration is disabled. Configure the real ERP environment before enabling sync.'
                : "Netsis catalog driver [{$driver}] is not implemented yet.";

            return new UnavailableCatalogGateway($driver, $reason);
        });
    }
}
