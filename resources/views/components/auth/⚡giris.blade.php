<?php

use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;

new #[Layout('layouts::app')] #[Title('Giriş - 29 Harf Avm B2B')] class extends Component
{
    //
};
?>

<div class="login-card">
    <div class="logo-wrap">
        <img src="{{ asset('dist/img/logo.svg') }}" alt="29 Harf Avm" height="56">
        <h1>29 Harf Avm B2B</h1>
        <p class="text-muted mb-0">Toptancı Giriş Paneli</p>
    </div>

    @if ($errors->any())
        <div class="alert alert-danger py-2">{{ $errors->first() }}</div>
    @endif

    <form method="POST" action="{{ url('/giris') }}">
        @csrf
        <div class="mb-3">
            <label class="form-label">Cari Kodu</label>
            <input type="text" name="cari_kodu" class="form-control" value="{{ old('cari_kodu') }}" placeholder="Örn: 120.01.001" autofocus required>
        </div>
        <div class="mb-3">
            <label class="form-label">Şifre</label>
            <input type="password" name="sifre" class="form-control" placeholder="Şifreniz" required>
        </div>
        <button type="submit" class="btn btn-primary w-100" style="background:#0c4a6e;border:none;">
            Giriş Yap
        </button>
    </form>

    @if(app()->environment('local'))
        <div class="mt-3 small text-muted text-center">
            Demo: <strong>120.01.001</strong> / <strong>123456</strong>
        </div>
    @endif
</div>
