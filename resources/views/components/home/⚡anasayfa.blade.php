<?php

use App\Livewire\Concerns\ManagesCart;
use App\Models\Banner;
use App\Models\CreditCardRate;
use App\Models\Product;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;

new #[Layout('layouts::app')] #[Title('Anasayfa - 29 Harf Avm B2B')] class extends Component
{
    use ManagesCart;

    public function mount(): void
    {
        $this->loadFavorites();
    }

    public function with(): array
    {
        return [
            'banners' => Banner::where('aktif', true)->orderBy('sira')->get(),
            'kampanyalar' => Product::aktif()->kampanyali()->latest()->take(8)->get(),
            'yeniUrunler' => Product::aktif()->yeniUrun()->latest()->take(8)->get(),
            'oneCikanlar' => Product::aktif()->latest()->take(8)->get(),
            'oranlar' => CreditCardRate::all(),
        ];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        @if($banners->count())
            <div class="swiper hero-swiper">
                <div class="swiper-wrapper">
                    @foreach($banners as $banner)
                        <div class="swiper-slide">
                            <div class="hero-slide" style="background-image:url('{{ $banner->gorsel }}')">
                                <div>
                                    <h2 class="h4 mb-1">{{ $banner->baslik }}</h2>
                                    @if($banner->link)
                                        <a href="{{ $banner->link }}" class="btn btn-sm btn-light">İncele</a>
                                    @endif
                                </div>
                            </div>
                        </div>
                    @endforeach
                </div>
                <div class="swiper-pagination"></div>
            </div>
        @endif

        <div class="d-flex justify-content-between align-items-center mb-3">
            <h2 class="page-title mb-0">Kampanyalı Ürünler</h2>
            <a href="{{ url('/kampanyalar') }}">Tümünü Gör</a>
        </div>
        <div class="row g-3 mb-4">
            @foreach($kampanyalar as $product)
                <div class="col-6 col-md-4 col-lg-3" wire:key="k-{{ $product->id }}">
                    @include('partials.product-card', ['product' => $product, 'favorites' => $favorites])
                </div>
            @endforeach
        </div>

        <div class="d-flex justify-content-between align-items-center mb-3">
            <h2 class="page-title mb-0">Yeni Ürünler</h2>
            <a href="{{ url('/yeni') }}">Tümünü Gör</a>
        </div>
        <div class="row g-3 mb-4">
            @foreach($yeniUrunler as $product)
                <div class="col-6 col-md-4 col-lg-3" wire:key="y-{{ $product->id }}">
                    @include('partials.product-card', ['product' => $product, 'favorites' => $favorites])
                </div>
            @endforeach
        </div>

        <h2 class="page-title">Öne Çıkan Ürünler</h2>
        <div class="row g-3 mb-4">
            @foreach($oneCikanlar as $product)
                <div class="col-6 col-md-4 col-lg-3" wire:key="o-{{ $product->id }}">
                    @include('partials.product-card', ['product' => $product, 'favorites' => $favorites])
                </div>
            @endforeach
        </div>

        @if($oranlar->count())
            <div class="table-panel">
                <h2 class="page-title">Kredi Kartı Oranları</h2>
                <div class="table-responsive">
                    <table class="table table-sm table-striped align-middle mb-0">
                        <thead>
                            <tr>
                                <th>Banka</th>
                                @for($i = 2; $i <= 9; $i++)
                                    <th class="text-center">{{ $i }} Taksit</th>
                                @endfor
                            </tr>
                        </thead>
                        <tbody>
                            @foreach($oranlar as $oran)
                                <tr>
                                    <td>{{ $oran->banka }}</td>
                                    @for($i = 2; $i <= 9; $i++)
                                        <td class="text-center">%{{ number_format($oran->{'taksit_'.$i}, 2) }}</td>
                                    @endfor
                                </tr>
                            @endforeach
                        </tbody>
                    </table>
                </div>
            </div>
        @endif
    </div>
</div>
