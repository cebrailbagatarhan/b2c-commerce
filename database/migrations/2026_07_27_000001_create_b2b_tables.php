<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::table('users', function (Blueprint $table) {
            $table->string('cari_kodu')->unique()->nullable()->after('id');
            $table->string('unvan')->nullable()->after('name');
            $table->string('telefon')->nullable();
            $table->boolean('is_admin')->default(false);
            $table->decimal('bakiye', 12, 2)->default(0);
        });

        Schema::create('categories', function (Blueprint $table) {
            $table->id();
            $table->string('slug')->unique();
            $table->string('name');
            $table->foreignId('parent_id')->nullable()->constrained('categories')->nullOnDelete();
            $table->integer('sort_order')->default(0);
            $table->timestamps();
        });

        Schema::create('products', function (Blueprint $table) {
            $table->id();
            $table->string('stok_kodu')->unique();
            $table->string('stok_adi');
            $table->text('aciklama')->nullable();
            $table->string('kategori1')->nullable();
            $table->string('kategori2')->nullable();
            $table->string('kategori3')->nullable();
            $table->string('kategori4')->nullable();
            $table->string('marka')->nullable();
            $table->string('br1')->default('AD');
            $table->string('br2')->nullable();
            $table->string('br3')->nullable();
            $table->decimal('pay2', 10, 2)->nullable();
            $table->decimal('payda2', 10, 2)->nullable();
            $table->decimal('pay3', 10, 2)->nullable();
            $table->decimal('payda3', 10, 2)->nullable();
            $table->string('min_satis')->default('1');
            $table->decimal('max_satis', 10, 2)->nullable();
            $table->decimal('fiyat1', 12, 2)->default(0);
            $table->decimal('fiyat2', 12, 2)->nullable();
            $table->decimal('fiyat3', 12, 2)->nullable();
            $table->decimal('fiyat4', 12, 2)->nullable();
            $table->decimal('fiyat5', 12, 2)->nullable();
            $table->decimal('alis_fiyat2', 12, 2)->nullable();
            $table->decimal('kdv_orani', 5, 2)->default(20);
            $table->string('barkod1')->nullable();
            $table->string('barkod2')->nullable();
            $table->string('barkod3')->nullable();
            $table->decimal('artirim_miktari', 10, 2)->default(1);
            $table->decimal('indirim', 10, 2)->default(0);
            $table->string('indirim_turu')->nullable();
            $table->unsignedBigInteger('kampanya_id')->nullable();
            $table->integer('durum')->default(1);
            $table->boolean('yeni')->default(false);
            $table->boolean('yeni_alim')->default(false);
            $table->integer('kampanya')->default(0);
            $table->string('gorsel')->nullable();
            $table->integer('stok_miktari')->default(100);
            $table->timestamps();
        });

        Schema::create('cart_items', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->foreignId('product_id')->constrained()->cascadeOnDelete();
            $table->decimal('adet', 10, 2)->default(1);
            $table->boolean('secili')->default(true);
            $table->timestamps();
            $table->unique(['user_id', 'product_id']);
        });

        Schema::create('favorites', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->foreignId('product_id')->constrained()->cascadeOnDelete();
            $table->timestamps();
            $table->unique(['user_id', 'product_id']);
        });

        Schema::create('orders', function (Blueprint $table) {
            $table->id();
            $table->string('siparis_no')->unique();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->decimal('toplam', 12, 2)->default(0);
            $table->decimal('kdv_toplam', 12, 2)->default(0);
            $table->decimal('genel_toplam', 12, 2)->default(0);
            $table->string('durum')->default('bekliyor');
            $table->text('not')->nullable();
            $table->timestamps();
        });

        Schema::create('order_items', function (Blueprint $table) {
            $table->id();
            $table->foreignId('order_id')->constrained()->cascadeOnDelete();
            $table->foreignId('product_id')->constrained()->cascadeOnDelete();
            $table->string('stok_kodu');
            $table->string('stok_adi');
            $table->decimal('adet', 10, 2);
            $table->decimal('birim_fiyat', 12, 2);
            $table->decimal('kdv_orani', 5, 2);
            $table->decimal('toplam', 12, 2);
            $table->timestamps();
        });

        Schema::create('cari_hareketler', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->date('tarih');
            $table->string('belge_no')->nullable();
            $table->string('aciklama');
            $table->string('tur')->default('borc');
            $table->decimal('borc', 12, 2)->default(0);
            $table->decimal('alacak', 12, 2)->default(0);
            $table->decimal('bakiye', 12, 2)->default(0);
            $table->timestamps();
        });

        Schema::create('payments', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->date('tarih');
            $table->string('odeme_turu');
            $table->string('aciklama')->nullable();
            $table->decimal('tutar', 12, 2);
            $table->string('durum')->default('onaylandi');
            $table->timestamps();
        });

        Schema::create('catalogs', function (Blueprint $table) {
            $table->id();
            $table->string('baslik');
            $table->string('dosya')->nullable();
            $table->string('kapak')->nullable();
            $table->boolean('aktif')->default(true);
            $table->timestamps();
        });

        Schema::create('pages', function (Blueprint $table) {
            $table->id();
            $table->string('baslik');
            $table->longText('icerik');
            $table->string('slug')->unique();
            $table->timestamps();
        });

        Schema::create('banners', function (Blueprint $table) {
            $table->id();
            $table->string('baslik')->nullable();
            $table->string('gorsel');
            $table->string('link')->nullable();
            $table->integer('sira')->default(0);
            $table->boolean('aktif')->default(true);
            $table->timestamps();
        });

        Schema::create('bank_accounts', function (Blueprint $table) {
            $table->id();
            $table->string('banka_adi');
            $table->string('hesap_adi');
            $table->string('iban');
            $table->string('sube')->nullable();
            $table->boolean('aktif')->default(true);
            $table->timestamps();
        });

        Schema::create('credit_card_rates', function (Blueprint $table) {
            $table->id();
            $table->string('banka');
            $table->decimal('taksit_2', 8, 2)->default(0);
            $table->decimal('taksit_3', 8, 2)->default(0);
            $table->decimal('taksit_4', 8, 2)->default(0);
            $table->decimal('taksit_5', 8, 2)->default(0);
            $table->decimal('taksit_6', 8, 2)->default(0);
            $table->decimal('taksit_7', 8, 2)->default(0);
            $table->decimal('taksit_8', 8, 2)->default(0);
            $table->decimal('taksit_9', 8, 2)->default(0);
            $table->timestamps();
        });

        Schema::create('user_cariler', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->string('cari_kodu');
            $table->string('unvan');
            $table->boolean('aktif')->default(true);
            $table->timestamps();
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('user_cariler');
        Schema::dropIfExists('credit_card_rates');
        Schema::dropIfExists('bank_accounts');
        Schema::dropIfExists('banners');
        Schema::dropIfExists('pages');
        Schema::dropIfExists('catalogs');
        Schema::dropIfExists('payments');
        Schema::dropIfExists('cari_hareketler');
        Schema::dropIfExists('order_items');
        Schema::dropIfExists('orders');
        Schema::dropIfExists('favorites');
        Schema::dropIfExists('cart_items');
        Schema::dropIfExists('products');
        Schema::dropIfExists('categories');
        Schema::table('users', function (Blueprint $table) {
            $table->dropColumn(['cari_kodu', 'unvan', 'telefon', 'is_admin', 'bakiye']);
        });
    }
};
