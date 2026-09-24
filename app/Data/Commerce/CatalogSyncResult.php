<?php

namespace App\Data\Commerce;

final readonly class CatalogSyncResult
{
    public function __construct(
        public string $source,
        public int $seen,
        public int $created,
        public int $updated,
        public int $unchanged,
    ) {}
}
