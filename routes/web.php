<?php

use Illuminate\Support\Facades\Auth;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\Route;
use Illuminate\Validation\ValidationException;

Route::livewire('/giris', 'auth.giris')->middleware('guest')->name('giris');

Route::post('/giris', function () {
    $data = request()->validate([
        'cari_kodu' => 'required|string',
        'sifre' => 'required|string',
    ]);

    $key = 'login:'.strtolower($data['cari_kodu']).'|'.request()->ip();

    if (RateLimiter::tooManyAttempts($key, 5)) {
        $seconds = RateLimiter::availableIn($key);
        throw ValidationException::withMessages([
            'cari_kodu' => "Çok fazla deneme. {$seconds} saniye sonra tekrar deneyin.",
        ]);
    }

    $user = \App\Models\User::where('cari_kodu', $data['cari_kodu'])->first();

    if (! $user || ! \Illuminate\Support\Facades\Hash::check($data['sifre'], $user->password)) {
        RateLimiter::hit($key, 60);

        return back()->withErrors(['cari_kodu' => 'Cari kodu veya şifre hatalı.'])->withInput();
    }

    RateLimiter::clear($key);
    Auth::login($user, true);
    request()->session()->regenerate();

    return redirect('/');
})->middleware('guest');

Route::post('/cikis', function () {
    Auth::logout();
    request()->session()->invalidate();
    request()->session()->regenerateToken();

    return redirect('/giris');
})->middleware('auth')->name('cikis');

Route::post('/_netrakod/cikis', function () {
    Auth::logout();
    request()->session()->invalidate();
    request()->session()->regenerateToken();

    return redirect('/giris');
})->middleware(['auth', 'admin'])->name('netrakod.cikis');

Route::get('/clear', function () {
    \Illuminate\Support\Facades\Artisan::call('optimize:clear');

    return redirect()->back()->with('status', 'Cache temizlendi');
})->middleware(['auth', 'admin']);

Route::middleware('auth')->group(function () {
    Route::livewire('/', 'home.anasayfa')->name('home');
    Route::livewire('/ara', 'products.urun-listesi')->defaults('mode', 'ara')->name('ara');
    Route::livewire('/yeni', 'products.urun-listesi')->defaults('mode', 'yeni')->name('yeni');
    Route::livewire('/yenialim', 'products.urun-listesi')->defaults('mode', 'yenialim')->name('yenialim');
    Route::livewire('/kampanyalar', 'products.urun-listesi')->defaults('mode', 'kampanyalar')->name('kampanyalar');
    Route::livewire('/kategori/{ana}/{alt?}', 'products.urun-listesi')
        ->defaults('mode', 'kategori')
        ->name('kategori');
    Route::livewire('/stok/{stokKodu}', 'products.urun-detay')->name('stok');
    Route::livewire('/sepetim', 'cart.sepetim')->name('sepetim');
    Route::livewire('/siparisgecmisi', 'orders.siparis-gecmisi')->name('siparisgecmisi');
    Route::livewire('/cariekstre', 'account.cari-ekstre')->name('cariekstre');
    Route::livewire('/odemelerim', 'account.odemelerim')->name('odemelerim');
    Route::livewire('/kataloglar', 'catalog.kataloglar')->name('kataloglar');
    Route::livewire('/sayfa/{id}', 'pages.sayfa-goster')->name('sayfa');
});

Route::middleware(['auth', 'admin'])->group(function () {
    Route::livewire('/_netrakod', 'admin.netrakod-panel')->name('netrakod');
});
