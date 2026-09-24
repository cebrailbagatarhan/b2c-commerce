<?php

use App\Models\Payment;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;
use Livewire\WithPagination;

new #[Layout('layouts::app')] #[Title('Ödemelerim - 29 Harf Avm B2B')] class extends Component
{
    use WithPagination;

    public function with(): array
    {
        return [
            'payments' => Payment::where('user_id', auth()->id())
                ->orderByDesc('tarih')
                ->paginate(20),
        ];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <h1 class="page-title">Ödemelerim</h1>
        <div class="table-panel">
            <div class="table-responsive">
                <table class="table table-hover align-middle mb-0">
                    <thead>
                        <tr>
                            <th>Tarih</th>
                            <th>Ödeme Türü</th>
                            <th>Açıklama</th>
                            <th>Durum</th>
                            <th class="text-end">Tutar</th>
                        </tr>
                    </thead>
                    <tbody>
                        @forelse($payments as $p)
                            <tr>
                                <td>{{ $p->tarih->format('d.m.Y') }}</td>
                                <td>{{ $p->odeme_turu }}</td>
                                <td>{{ $p->aciklama }}</td>
                                <td><span class="badge bg-success">{{ ucfirst($p->durum) }}</span></td>
                                <td class="text-end fw-semibold">{{ number_format($p->tutar, 2, ',', '.') }} ₺</td>
                            </tr>
                        @empty
                            <tr><td colspan="5" class="text-center text-muted py-4">Ödeme kaydı yok.</td></tr>
                        @endforelse
                    </tbody>
                </table>
            </div>
            <div class="mt-3">{{ $payments->links() }}</div>
        </div>
    </div>
</div>
