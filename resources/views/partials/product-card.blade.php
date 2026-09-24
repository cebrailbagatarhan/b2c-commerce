@php
    $isFav = in_array($product->id, $favorites ?? [], true);
    $min = (float) ($product->min_satis ?: 1);
@endphp
<div class="product-card" x-data="{ adet: {{ $min }} }">
    @if($product->yeni)
        <span class="badge bg-success badge-yeni">Yeni</span>
    @endif
    @if($product->kampanya)
        <span class="badge badge-kampanya" style="right:44px">Kampanya</span>
    @endif

    <button type="button" class="fav-btn {{ $isFav ? 'active' : '' }}" wire:click="favoriEkle({{ $product->id }})" title="Favori">
        <i class="{{ $isFav ? 'fas' : 'far' }} fa-heart"></i>
    </button>

    <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="img-wrap">
        <img src="{{ $product->gorsel_url }}" alt="{{ $product->stok_adi }}" loading="lazy">
    </a>

    <div class="body">
        <div class="stok-kodu">{{ $product->stok_kodu }}</div>
        <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="stok-adi text-dark">{{ $product->stok_adi }}</a>
        <div class="mb-2">
            <span class="fiyat">{{ number_format($product->fiyat1, 2, ',', '.') }} ₺</span>
            @if($product->fiyat4 && $product->fiyat4 > $product->fiyat1)
                <span class="liste-fiyat">{{ number_format($product->fiyat4, 2, ',', '.') }} ₺</span>
            @endif
        </div>
        <div class="d-flex justify-content-between align-items-center gap-2">
            <div class="qty-control">
                <button type="button" class="btn btn-outline-secondary btn-sm" @click="adet = Math.max({{ $min }}, adet - {{ (float) ($product->artirim_miktari ?: 1) }})">−</button>
                <input type="number" class="form-control form-control-sm" x-model.number="adet" min="{{ $min }}" step="any">
                <button type="button" class="btn btn-outline-secondary btn-sm" @click="adet = adet + {{ (float) ($product->artirim_miktari ?: 1) }}">+</button>
            </div>
            <button type="button" class="btn btn-sm btn-primary" style="background:#0c4a6e;border:none;" @click="$wire.sepeteAt({{ $product->id }}, adet)">
                <i class="fas fa-cart-plus"></i>
            </button>
        </div>
    </div>
</div>
