<?php

use App\Models\CartItem;
use App\Models\Favorite;
use App\Models\Product;
use Livewire\Component;

new class extends Component
{
    public Product $product;
    public array $favorites = [];
    public float $adet = 1;
    public bool $compact = false;

    public function mount(Product $product, array $favorites = [], bool $compact = false): void
    {
        $this->product = $product;
        $this->favorites = $favorites;
        $this->compact = $compact;
        $this->adet = (float) ($product->min_satis ?: 1);
    }

    public function updatedAdet($value): void { $this->clampAdet(); }

    protected function clampAdet(): void
    {
        $min = (float) ($this->product->min_satis ?: 1);
        $this->adet = max($min, (float) $this->adet);
        if ($this->product->max_satis) $this->adet = min($this->adet, (float) $this->product->max_satis);
        if ($this->product->stok_miktari !== null) $this->adet = min($this->adet, (float) $this->product->stok_miktari);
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
        if (! auth()->check()) { $this->redirect('/giris'); return; }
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
        if (! auth()->check()) { $this->redirect('/giris'); return; }
        $existing = Favorite::where('user_id', auth()->id())->where('product_id', $this->product->id)->first();
        if ($existing) {
            $existing->delete();
            $this->favorites = array_values(array_diff($this->favorites, [$this->product->id]));
            $this->dispatch('swal', icon: 'info', title: 'Favorilerden çıkarıldı', timer: 1200);
        } else {
            Favorite::create(['user_id' => auth()->id(), 'product_id' => $this->product->id]);
            $this->favorites[] = $this->product->id;
            $this->dispatch('swal', icon: 'success', title: 'Favorilere eklendi', timer: 1200);
        }
    }

    public function isFavorite(): bool
    {
        return in_array($this->product->id, $this->favorites, true);
    }
};
?>

@if($compact)
    <div class="d-flex justify-content-end align-items-center gap-2">
        <div class="qty-control">
            <button type="button" class="btn btn-outline-secondary btn-sm" wire:click="minus">−</button>
            <input type="number" class="form-control form-control-sm" wire:model.live="adet" min="1" step="any">
            <button type="button" class="btn btn-outline-secondary btn-sm" wire:click="plus">+</button>
        </div>
        <button type="button" class="btn btn-sm btn-outline-danger" wire:click="favoriEkle" title="Favori">
            <i class="{{ $this->isFavorite() ? 'fas' : 'far' }} fa-heart"></i>
        </button>
        <button type="button" class="btn btn-sm btn-primary" style="background:#0c4a6e;border:none;" wire:click="sepeteAt">
            <i class="fas fa-cart-plus"></i>
        </button>
    </div>
@else
    <div class="product-card">
        @if($product->yeni)<span class="badge bg-success badge-yeni">Yeni</span>@endif
        @if($product->kampanya)<span class="badge badge-kampanya">Kampanya</span>@endif
        <button type="button" class="fav-btn {{ $this->isFavorite() ? 'active' : '' }}" wire:click="favoriEkle" title="Favori">
            <i class="{{ $this->isFavorite() ? 'fas' : 'far' }} fa-heart"></i>
        </button>
        <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="img-wrap"><img src="{{ $product->gorsel_url }}" alt="{{ $product->stok_adi }}"></a>
        <div class="body">
            <div class="stok-kodu">{{ $product->stok_kodu }}</div>
            <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="stok-adi text-dark">{{ $product->stok_adi }}</a>
            <div class="mb-2">
                <span class="fiyat">{{ number_format($product->fiyat1, 2, ',', '.') }} ₺</span>
                @if($product->fiyat4 && $product->fiyat4 > $product->fiyat1)<span class="liste-fiyat">{{ number_format($product->fiyat4, 2, ',', '.') }} ₺</span>@endif
            </div>
            <div class="d-flex justify-content-between align-items-center gap-2">
                <div class="qty-control">
                    <button type="button" class="btn btn-outline-secondary btn-sm" wire:click="minus">−</button>
                    <input type="number" class="form-control form-control-sm" wire:model.live="adet" min="1" step="any">
                    <button type="button" class="btn btn-outline-secondary btn-sm" wire:click="plus">+</button>
                </div>
                <button type="button" class="btn btn-sm btn-primary" style="background:#0c4a6e;border:none;" wire:click="sepeteAt"><i class="fas fa-cart-plus"></i></button>
            </div>
        </div>
    </div>
@endif
