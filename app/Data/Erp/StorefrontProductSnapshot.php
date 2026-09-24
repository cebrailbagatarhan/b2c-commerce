<?php

namespace App\Data\Erp;

use DateTimeImmutable;
use InvalidArgumentException;

final readonly class StorefrontProductSnapshot
{
    public function __construct(
        public string $stockCode,
        public string $name,
        public string $unit,
        public ?string $description,
        public ?string $brand,
        public ?string $barcode,
        public string $vatRate,
        public ?string $publicPrice,
        public ?string $compareAtPrice,
        public string $stockQuantity,
        public bool $active,
        public ?string $externalVersion = null,
        public ?DateTimeImmutable $erpUpdatedAt = null,
    ) {
        if (trim($this->stockCode) === '') {
            throw new InvalidArgumentException('ERP stock code cannot be empty.');
        }

        if (trim($this->name) === '') {
            throw new InvalidArgumentException('ERP product name cannot be empty.');
        }

        if (trim($this->unit) === '') {
            throw new InvalidArgumentException('ERP product unit cannot be empty.');
        }
    }
}
