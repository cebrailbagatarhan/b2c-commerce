<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('storefront_products', function (Blueprint $table) {
            $table->id();

            // Stable identity coming from Logo Netsis.
            $table->string('erp_stock_code', 64)->unique();

            // B2C-owned presentation data.
            $table->string('slug')->unique();
            $table->string('name');
            $table->text('description')->nullable();
            $table->string('brand')->nullable()->index();
            $table->string('unit', 16)->default('AD');
            $table->string('barcode', 64)->nullable()->index();

            // Public B2C commerce data. Do not populate from B2B prices.
            $table->decimal('vat_rate', 5, 2)->default(20);
            $table->decimal('public_price', 14, 2)->nullable();
            $table->decimal('compare_at_price', 14, 2)->nullable();
            $table->decimal('stock_quantity', 14, 3)->default(0);

            // Netsis activity and B2C publication are deliberately separate.
            $table->boolean('is_active')->default(false)->index();
            $table->boolean('is_published')->default(false)->index();
            $table->timestamp('published_at')->nullable();

            // Sync metadata for idempotent / incremental imports.
            $table->string('external_version', 128)->nullable();
            $table->string('sync_checksum', 64)->nullable();
            $table->timestamp('erp_updated_at')->nullable()->index();
            $table->timestamp('synced_at')->nullable()->index();

            $table->timestamps();

            $table->index(['is_published', 'is_active', 'name']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('storefront_products');
    }
};
