<?php

namespace App\Services\Erp;

use App\Contracts\Erp\CatalogGateway;
use DateTimeInterface;
use RuntimeException;

final class UnavailableCatalogGateway implements CatalogGateway
{
    public function __construct(
        private readonly string $sourceName,
        private readonly string $reason,
    ) {}

    public function configured(): bool
    {
        return false;
    }

    public function source(): string
    {
        return $this->sourceName;
    }

    public function products(?DateTimeInterface $changedSince = null): iterable
    {
        throw new RuntimeException($this->reason);
    }
}
