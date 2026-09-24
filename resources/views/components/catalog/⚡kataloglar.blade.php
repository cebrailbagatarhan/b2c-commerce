<?php

use App\Models\Catalog;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;

new #[Layout('layouts::app')] #[Title('Kataloglar - 29 Harf Avm B2B')] class extends Component
{
    public function with(): array
    {
        return [
            'catalogs' => Catalog::where('aktif', true)->latest()->get(),
        ];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <h1 class="page-title">Kataloglar</h1>
        <div class="row g-3">
            @forelse($catalogs as $catalog)
                <div class="col-md-4 col-lg-3">
                    <div class="product-card p-3 text-center">
                        <div class="mb-3" style="height:160px;background:#e8eef5;border-radius:6px;display:flex;align-items:center;justify-content:center">
                            <i class="fas fa-book fa-3x text-muted"></i>
                        </div>
                        <h5>{{ $catalog->baslik }}</h5>
                        <a href="{{ $catalog->dosya ?: '#' }}" class="btn btn-sm btn-primary" style="background:#0c4a6e;border:none" @if($catalog->dosya) target="_blank" @endif>
                            İncele / İndir
                        </a>
                    </div>
                </div>
            @empty
                <div class="col-12"><div class="alert alert-light border">Katalog bulunamadı.</div></div>
            @endforelse
        </div>
    </div>
</div>
