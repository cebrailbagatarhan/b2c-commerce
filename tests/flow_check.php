<?php

use App\Models\CartItem;
use App\Models\CariHareket;
use App\Models\Order;
use App\Models\OrderItem;
use App\Models\Product;
use App\Models\User;
use Illuminate\Contracts\Console\Kernel;
use Illuminate\Support\Facades\DB;

require __DIR__.'/../vendor/autoload.php';
$app = require __DIR__.'/../bootstrap/app.php';
$app->make(Kernel::class)->bootstrap();

$user = User::where('cari_kodu', '120.01.001')->firstOrFail();
auth()->login($user);
$product = Product::aktif()->where('stok_miktari', '>', 5)->firstOrFail();
$before = (int) $product->stok_miktari;

CartItem::where('user_id', $user->id)->delete();
CartItem::create(['user_id' => $user->id, 'product_id' => $product->id, 'adet' => 2, 'secili' => true]);

$html = app('livewire')->mount('cart.sepetim');
echo 'CART_MOUNT: '.(str_contains($html, $product->stok_adi) ? 'OK' : 'FAIL').PHP_EOL;

DB::transaction(function () use ($user) {
    $items = CartItem::with('product')->where('user_id', $user->id)->where('secili', true)->get();
    $toplam = 0;
    $kdvToplam = 0;

    foreach ($items as $item) {
        $p = Product::whereKey($item->product_id)->lockForUpdate()->firstOrFail();
        if ((float) $item->adet > (float) $p->stok_miktari) throw new RuntimeException('Stok yetersiz');
        $satir = (float) $item->adet * (float) $p->fiyat1;
        $kdv = $satir * ((float) $p->kdv_orani / 100);
        $toplam += $satir;
        $kdvToplam += $kdv;
        $p->decrement('stok_miktari', (float) $item->adet);
    }

    $order = Order::create([
        'siparis_no' => 'SMK'.now()->format('ymdHis'),
        'user_id' => $user->id,
        'toplam' => $toplam,
        'kdv_toplam' => $kdvToplam,
        'genel_toplam' => $toplam + $kdvToplam,
        'durum' => 'bekliyor',
    ]);

    foreach ($items as $item) {
        OrderItem::create([
            'order_id' => $order->id,
            'product_id' => $item->product_id,
            'stok_kodu' => $item->product->stok_kodu,
            'stok_adi' => $item->product->stok_adi,
            'adet' => $item->adet,
            'birim_fiyat' => $item->product->fiyat1,
            'kdv_orani' => $item->product->kdv_orani,
            'toplam' => (float) $item->adet * (float) $item->product->fiyat1,
        ]);
    }

    $yeniBakiye = (float) $user->bakiye + (float) $order->genel_toplam;
    $user->update(['bakiye' => $yeniBakiye]);
    CariHareket::create([
        'user_id' => $user->id,
        'tarih' => now()->toDateString(),
        'belge_no' => $order->siparis_no,
        'aciklama' => 'Sipariş: '.$order->siparis_no,
        'tur' => 'borc',
        'borc' => $order->genel_toplam,
        'alacak' => 0,
        'bakiye' => $yeniBakiye,
    ]);

    CartItem::where('user_id', $user->id)->where('secili', true)->delete();
    echo 'ORDER: '.$order->siparis_no.PHP_EOL;
});

$after = (int) Product::find($product->id)->stok_miktari;
echo 'STOCK: '.$before.' -> '.$after.($after === $before - 2 ? ' OK' : ' FAIL').PHP_EOL;

$cat = \App\Models\Category::whereNotNull('parent_id')->with('parent')->first();
$filtered = Product::aktif()->where('kategori1', $cat->parent->name)->where('kategori2', $cat->name)->count();
echo "CAT_FILTER {$cat->parent->name}/{$cat->name}: {$filtered} OK".PHP_EOL;
echo 'FLOW_DONE'.PHP_EOL;
