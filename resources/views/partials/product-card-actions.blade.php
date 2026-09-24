@php
    $isFav = in_array($product->id, $favorites ?? [], true);
    $min = (float) ($product->min_satis ?: 1);
@endphp
<div class="d-flex justify-content-end align-items-center gap-2" x-data="{ adet: {{ $min }} }">
    <div class="qty-control">
        <button type="button" class="btn btn-outline-secondary btn-sm" @click="adet = Math.max({{ $min }}, adet - 1)">−</button>
        <input type="number" class="form-control form-control-sm" x-model.number="adet" min="{{ $min }}" step="any">
        <button type="button" class="btn btn-outline-secondary btn-sm" @click="adet = adet + 1">+</button>
    </div>
    <button type="button" class="btn btn-sm btn-outline-danger" wire:click="favoriEkle({{ $product->id }})" title="Favori">
        <i class="{{ $isFav ? 'fas' : 'far' }} fa-heart"></i>
    </button>
    <button type="button" class="btn btn-sm btn-primary" style="background:#0c4a6e;border:none;" @click="$wire.sepeteAt({{ $product->id }}, adet)">
        <i class="fas fa-cart-plus"></i>
    </button>
</div>
