<?php

use App\Models\CartItem;
use App\Models\Favorite;
use App\Models\Product;
use Livewire\Attributes\Layout;
use Livewire\Component;

new #[Layout('layouts::app')] class extends Component
{
    public Product $product;
    public float $adet = 1;
    public array $favorites = [];

    public function mount(string $stokKodu): void
    {
        $this->product = Product::where('stok_kodu', $stokKodu)->firstOrFail();
        $this->adet = (float) ($this->product->min_satis ?: 1);
        $this->favorites = auth()->user()?->favoriteProductIds() ?? [];
    }

    public function updatedAdet(): void { $this->clampAdet(); }

    protected function clampAdet(): void
    {
        $min = (float) ($this->product->min_satis ?: 1);
        $this->adet = max($min, (float) $this->adet);
        if ($this->product->max_satis) $this->adet = min($this->adet, (float) $this->product->max_satis);
        $this->adet = min($this->adet, (float) $this->product->stok_miktari);
    }

    public function plus(): void
    {
        $this->adet += (float) ($this->product->artirim_miktari ?: 1);
        $this->clampAdet();
    }

    public function minus(): void
    {
        $min = (float) ($this->product->min_satis ?: 1);
        $this->adet = max($min, $this->adet - (float) ($this->product->artirim_miktari ?: 1));
    }

    public function sepeteAt(): void
    {
        $this->clampAdet();
        if ((float) $this->product->stok_miktari <= 0) {
            $this->dispatch('swal', icon: 'warning', title: 'Stok yok', timer: 1600);
            return;
        }
        $item = CartItem::firstOrNew(['user_id' => auth()->id(), 'product_id' => $this->product->id]);
        $yeniAdet = ($item->exists ? (float) $item->adet : 0) + $this->adet;
        $item->adet = min($yeniAdet, (float) $this->product->stok_miktari);
        $item->secili = true;
        $item->save();
        $this->dispatch('swal', icon: 'success', title: 'Sepete eklendi', timer: 1400);
        $this->dispatch('cart-updated');
    }

    public function favoriEkle(): void
    {
        $existing = Favorite::where('user_id', auth()->id())->where('product_id', $this->product->id)->first();
        if ($existing) {
            $existing->delete();
            $this->favorites = array_values(array_diff($this->favorites, [$this->product->id]));
        } else {
            Favorite::create(['user_id' => auth()->id(), 'product_id' => $this->product->id]);
            $this->favorites[] = $this->product->id;
        }
    }

    public function rendering($view): void
    {
        $view->title($this->product->stok_adi.' - 29 Harf Avm B2B');
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <nav aria-label="breadcrumb" class="mb-3">
            <ol class="breadcrumb mb-0">
                <li class="breadcrumb-item"><a href="{{ url('/') }}">Anasayfa</a></li>
                @if($product->kategori1)<li class="breadcrumb-item">{{ $product->kategori1 }}</li>@endif
                @if($product->kategori2)<li class="breadcrumb-item">{{ $product->kategori2 }}</li>@endif
                <li class="breadcrumb-item active">{{ $product->stok_kodu }}</li>
            </ol>
        </nav>
        <div class="row g-4">
            <div class="col-md-5">
                <div class="bg-white border rounded p-3 text-center">
                    <a href="{{ $product->gorsel_url }}" data-fancybox="gallery">
                        <img src="{{ $product->gorsel_url }}" alt="{{ $product->stok_adi }}" class="img-fluid" style="max-height:420px">
                    </a>
                </div>
            </div>
            <div class="col-md-7">
                <div class="bg-white border rounded p-4">
                    <div class="d-flex justify-content-between">
                        <div class="text-muted">{{ $product->stok_kodu }}</div>
                        <button class="btn btn-sm {{ in_array($product->id, $favorites) ? 'btn-danger' : 'btn-outline-danger' }}" wire:click="favoriEkle"><i class="fas fa-heart"></i></button>
                    </div>
                    <h1 class="h3 mt-2">{{ $product->stok_adi }}</h1>
                    @if($product->marka)<div class="mb-2"><span class="badge bg-light text-dark">{{ $product->marka }}</span></div>@endif
                    <div class="mb-3">
                        <span class="fiyat" style="font-size:1.6rem">{{ number_format($product->fiyat1, 2, ',', '.') }} ₺</span>
                        <span class="text-muted small">+ KDV %{{ number_format($product->kdv_orani, 0) }}</span>
                        @if($product->fiyat4)<div class="liste-fiyat">Liste: {{ number_format($product->fiyat4, 2, ',', '.') }} ₺</div>@endif
                    </div>
                    <p class="text-muted">{{ $product->aciklama ?: 'Ürün açıklaması bulunmuyor.' }}</p>
                    <div class="row g-2 mb-3 small">
                        <div class="col-6"><strong>Birim:</strong> {{ $product->br1 }}</div>
                        <div class="col-6"><strong>Barkod:</strong> {{ $product->barkod1 ?: '-' }}</div>
                        <div class="col-6"><strong>Min. Satış:</strong> {{ $product->min_satis }}</div>
                        <div class="col-6"><strong>Stok:</strong> {{ $product->stok_miktari }}</div>
                    </div>
                    <div class="d-flex align-items-center gap-3">
                        <div class="qty-control">
                            <button type="button" class="btn btn-outline-secondary" wire:click="minus">−</button>
                            <input type="number" class="form-control" wire:model.live="adet" style="width:70px">
                            <button type="button" class="btn btn-outline-secondary" wire:click="plus">+</button>
                        </div>
                        <button type="button" class="btn btn-lg text-white" style="background:#c2410c" wire:click="sepeteAt"><i class="fas fa-cart-plus me-1"></i> Sepete At</button>
                    </div>
                </div>
            </div>
        </div>
    </div>
</div>
