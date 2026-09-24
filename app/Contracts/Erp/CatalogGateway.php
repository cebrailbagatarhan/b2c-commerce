<?php

namespace App\Contracts\Erp;

use App\Data\Erp\StorefrontProductSnapshot;
use DateTimeInterface;

interface CatalogGateway
{
    public function configured(): bool;

    public function source(): string;

    /**
     * @return iterable<StorefrontProductSnapshot>
     */
    public function products(?DateTimeInterface $changedSince = null): iterable;
}
