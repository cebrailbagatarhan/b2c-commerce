<?php

use App\Models\CariHareket;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;
use Livewire\WithPagination;

new #[Layout('layouts::app')] #[Title('Cari Ekstre - 29 Harf Avm B2B')] class extends Component
{
    use WithPagination;

    public function with(): array
    {
        return [
            'hareketler' => CariHareket::where('user_id', auth()->id())
                ->orderByDesc('tarih')
                ->orderByDesc('id')
                ->paginate(20),
            'bakiye' => auth()->user()->bakiye,
        ];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <div class="d-flex justify-content-between align-items-center mb-3">
            <h1 class="page-title mb-0">Cari Ekstre</h1>
            <div class="badge bg-primary fs-6">Bakiye: {{ number_format($bakiye, 2, ',', '.') }} ₺</div>
        </div>
        <div class="table-panel">
            <div class="table-responsive">
                <table class="table table-striped align-middle mb-0" id="cariTable">
                    <thead>
                        <tr>
                            <th>Tarih</th>
                            <th>Belge No</th>
                            <th>Açıklama</th>
                            <th class="text-end">Borç</th>
                            <th class="text-end">Alacak</th>
                            <th class="text-end">Bakiye</th>
                        </tr>
                    </thead>
                    <tbody>
                        @forelse($hareketler as $h)
                            <tr>
                                <td>{{ $h->tarih->format('d.m.Y') }}</td>
                                <td>{{ $h->belge_no }}</td>
                                <td>{{ $h->aciklama }}</td>
                                <td class="text-end">{{ $h->borc > 0 ? number_format($h->borc, 2, ',', '.').' ₺' : '-' }}</td>
                                <td class="text-end">{{ $h->alacak > 0 ? number_format($h->alacak, 2, ',', '.').' ₺' : '-' }}</td>
                                <td class="text-end fw-semibold">{{ number_format($h->bakiye, 2, ',', '.') }} ₺</td>
                            </tr>
                        @empty
                            <tr><td colspan="6" class="text-center text-muted py-4">Hareket bulunamadı.</td></tr>
                        @endforelse
                    </tbody>
                </table>
            </div>
            <div class="mt-3">{{ $hareketler->links() }}</div>
        </div>
    </div>
</div>
