<?php

use App\Livewire\Concerns\ManagesCart;
use App\Models\Category;
use App\Models\Product;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Attributes\Url;
use Livewire\Component;
use Livewire\WithPagination;

new #[Layout('layouts::app')] #[Title('Ürünler - 29 Harf Avm B2B')] class extends Component
{
    use WithPagination;
    use ManagesCart;

    #[Url]
    public string $q = '';
    public string $colGorunum = '3';
    public string $mode = 'ara';
    public ?string $anaSlug = null;
    public ?string $altSlug = null;
    public string $pageTitle = 'Ürün Arama';

    public function mount(string $mode = 'ara', ?string $ana = null, ?string $alt = null): void
    {
        $this->mode = $mode;
        $this->anaSlug = $ana;
        $this->altSlug = $alt;
        $this->q = request('q', $this->q);
        $this->loadFavorites();

        $this->pageTitle = match ($mode) {
            'yeni' => 'Yeni Ürünler',
            'yenialim' => 'Yeni Alımlar',
            'kampanyalar' => 'Kampanyalar',
            'kategori' => 'Kategori',
            default => $this->q ? 'Arama: '.$this->q : 'Ürün Arama',
        };

        if ($mode === 'kategori' && $ana) {
            $cat = Category::where('slug', $alt ?: $ana)->first();
            if (! $cat) abort(404, 'Kategori bulunamadı.');
            $this->pageTitle = $cat->name;
        }
    }

    public function updatingQ(): void { $this->resetPage(); }
    public function setCol(string $col): void { $this->colGorunum = $col; }

    public function with(): array
    {
        $query = Product::aktif();

        if ($this->mode === 'yeni') {
            $query->yeniUrun();
        } elseif ($this->mode === 'yenialim') {
            $query->yeniAlim();
        } elseif ($this->mode === 'kampanyalar') {
            $query->kampanyali();
        } elseif ($this->mode === 'kategori') {
            $slug = $this->altSlug ?: $this->anaSlug;
            $cat = Category::with('parent')->where('slug', $slug)->first();
            if (! $cat) abort(404, 'Kategori bulunamadı.');
            if ($cat->parent_id) {
                $query->where('kategori1', $cat->parent->name)->where('kategori2', $cat->name);
            } else {
                $query->where('kategori1', $cat->name);
            }
        } elseif ($this->q !== '') {
            $term = '%'.$this->q.'%';
            $query->where(function ($q) use ($term) {
                $q->where('stok_adi', 'like', $term)
                    ->orWhere('stok_kodu', 'like', $term)
                    ->orWhere('barkod1', 'like', $term)
                    ->orWhere('marka', 'like', $term);
            });
        }

        $colClass = match ($this->colGorunum) {
            '4' => 'col-6 col-md-4',
            '12', '12 list' => 'col-12',
            default => 'col-6 col-md-4 col-lg-3',
        };

        return [
            'products' => $query->orderBy('stok_adi')->paginate(24),
            'colClass' => $colClass,
            'isList' => $this->colGorunum === '12 list',
        ];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <div class="d-flex justify-content-between align-items-center flex-wrap gap-2 mb-3">
            <h1 class="page-title mb-0">{{ $pageTitle }}</h1>
            <div class="view-toggle btn-group">
                <button type="button" class="btn btn-outline-secondary btn-sm {{ $colGorunum === '3' ? 'active' : '' }}" wire:click="setCol('3')" title="4'lü"><i class="fas fa-th"></i></button>
                <button type="button" class="btn btn-outline-secondary btn-sm {{ $colGorunum === '4' ? 'active' : '' }}" wire:click="setCol('4')" title="3'lü"><i class="fas fa-th-large"></i></button>
                <button type="button" class="btn btn-outline-secondary btn-sm {{ $colGorunum === '12' ? 'active' : '' }}" wire:click="setCol('12')" title="Tam"><i class="fas fa-square"></i></button>
                <button type="button" class="btn btn-outline-secondary btn-sm {{ $colGorunum === '12 list' ? 'active' : '' }}" wire:click="setCol('12 list')" title="Liste"><i class="fas fa-list"></i></button>
            </div>
        </div>
        @if($mode === 'ara')
            <form class="mb-3" wire:submit.prevent="$refresh">
                <div class="input-group" style="max-width:480px">
                    <input type="text" class="form-control" wire:model.live.debounce.400ms="q" placeholder="Ürün ara...">
                    <button class="btn btn-search" type="submit"><i class="fas fa-search"></i></button>
                </div>
            </form>
        @endif
        <div class="row g-3">
            @forelse($products as $product)
                <div class="{{ $colClass }}" wire:key="p-{{ $product->id }}-{{ $colGorunum }}">
                    @if($isList)
                        <div class="product-card product-list-row d-flex align-items-center p-2 gap-2">
                            <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="img-wrap me-2 flex-shrink-0">
                                <img src="{{ $product->gorsel_url }}" alt="{{ $product->stok_adi }}" loading="lazy">
                            </a>
                            <div class="flex-grow-1">
                                <div class="stok-kodu">{{ $product->stok_kodu }}</div>
                                <a href="{{ url('/stok/'.$product->stok_kodu) }}" class="fw-semibold text-dark">{{ $product->stok_adi }}</a>
                                <div class="text-muted small">{{ $product->kategori1 }} / {{ $product->kategori2 }}</div>
                            </div>
                            <div class="text-end me-2" style="min-width:90px"><div class="fiyat">{{ number_format($product->fiyat1, 2, ',', '.') }} ₺</div></div>
                            <div style="min-width:180px">@include('partials.product-card-actions', ['product' => $product, 'favorites' => $favorites])</div>
                        </div>
                    @else
                        @include('partials.product-card', ['product' => $product, 'favorites' => $favorites])
                    @endif
                </div>
            @empty
                <div class="col-12"><div class="alert alert-light border">Ürün bulunamadı.</div></div>
            @endforelse
        </div>
        <div class="mt-4">{{ $products->links() }}</div>
    </div>
</div>
