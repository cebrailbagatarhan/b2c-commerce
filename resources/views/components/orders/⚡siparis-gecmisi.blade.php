<?php

use App\Models\Order;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;
use Livewire\WithPagination;

new #[Layout('layouts::app')] #[Title('Sipariş Geçmişi - 29 Harf Avm B2B')] class extends Component
{
    use WithPagination;
    public ?int $selected = null;

    public function detay(int $id): void
    {
        $this->selected = $this->selected === $id ? null : $id;
    }

    public function with(): array
    {
        return ['orders' => Order::with('items')->where('user_id', auth()->id())->latest()->paginate(15)];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <h1 class="page-title">Sipariş Geçmişi</h1>
        <div class="table-panel">
            <div class="table-responsive">
                <table class="table table-hover align-middle mb-0">
                    <thead><tr><th>Sipariş No</th><th>Tarih</th><th>Durum</th><th class="text-end">Toplam</th><th></th></tr></thead>
                    <tbody>
                    @forelse($orders as $order)
                        <tr>
                            <td class="fw-semibold">{{ $order->siparis_no }}</td>
                            <td>{{ $order->created_at->format('d.m.Y H:i') }}</td>
                            <td><span class="badge bg-warning text-dark">{{ ucfirst($order->durum) }}</span></td>
                            <td class="text-end">{{ number_format($order->genel_toplam, 2, ',', '.') }} ₺</td>
                            <td class="text-end"><button class="btn btn-sm btn-outline-primary" wire:click="detay({{ $order->id }})">Detay</button></td>
                        </tr>
                        @if($selected === $order->id)
                            <tr><td colspan="5" class="bg-light">
                                <table class="table table-sm mb-0">
                                    <thead><tr><th>Stok Kodu</th><th>Ürün</th><th>Adet</th><th>Birim</th><th class="text-end">Toplam</th></tr></thead>
                                    <tbody>
                                    @foreach($order->items as $item)
                                        <tr>
                                            <td>{{ $item->stok_kodu }}</td><td>{{ $item->stok_adi }}</td>
                                            <td>{{ number_format($item->adet, 0) }}</td>
                                            <td>{{ number_format($item->birim_fiyat, 2, ',', '.') }} ₺</td>
                                            <td class="text-end">{{ number_format($item->toplam, 2, ',', '.') }} ₺</td>
                                        </tr>
                                    @endforeach
                                    </tbody>
                                </table>
                            </td></tr>
                        @endif
                    @empty
                        <tr><td colspan="5" class="text-center text-muted py-4">Henüz siparişiniz yok.</td></tr>
                    @endforelse
                    </tbody>
                </table>
            </div>
            <div class="mt-3">{{ $orders->links() }}</div>
        </div>
    </div>
</div>
