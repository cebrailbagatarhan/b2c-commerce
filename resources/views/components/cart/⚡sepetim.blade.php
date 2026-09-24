<?php

use App\Models\CartItem;
use App\Models\CariHareket;
use App\Models\Order;
use App\Models\OrderItem;
use App\Models\Product;
use Illuminate\Support\Facades\DB;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;

new #[Layout('layouts::app')] #[Title('Sepetim - 29 Harf Avm B2B')] class extends Component
{
    public function tumunuSec(): void
    {
        CartItem::where('user_id', auth()->id())->update(['secili' => true]);
    }

    public function secimleriKaldir(): void
    {
        CartItem::where('user_id', auth()->id())->update(['secili' => false]);
    }

    public function bosalt(): void
    {
        CartItem::where('user_id', auth()->id())->delete();
        $this->dispatch('swal', icon: 'success', title: 'Sepet boşaltıldı', timer: 1200);
        $this->dispatch('cart-updated');
    }

    public function secilenleriSil(): void
    {
        CartItem::where('user_id', auth()->id())->where('secili', true)->delete();
        $this->dispatch('swal', icon: 'success', title: 'Seçilenler silindi', timer: 1200);
        $this->dispatch('cart-updated');
    }

    public function updateAdet(int $id, $adet): void
    {
        $item = CartItem::with('product')->where('user_id', auth()->id())->findOrFail($id);
        $max = $item->product ? (float) $item->product->stok_miktari : (float) $adet;
        $item->update(['adet' => max(1, min((float) $adet, $max))]);
        $this->dispatch('cart-updated');
    }

    public function toggleSecili(int $id): void
    {
        $item = CartItem::where('user_id', auth()->id())->findOrFail($id);
        $item->update(['secili' => ! $item->secili]);
    }

    public function sil(int $id): void
    {
        CartItem::where('user_id', auth()->id())->where('id', $id)->delete();
        $this->dispatch('cart-updated');
    }

    public function tamamla(): void
    {
        $items = CartItem::with('product')
            ->where('user_id', auth()->id())
            ->where('secili', true)
            ->get();

        if ($items->isEmpty()) {
            $this->dispatch('swal', icon: 'warning', title: 'Seçili ürün yok', text: 'Sipariş için ürün seçin.');
            return;
        }

        foreach ($items as $item) {
            if (! $item->product) {
                $this->dispatch('swal', icon: 'error', title: 'Ürün bulunamadı', text: 'Sepette geçersiz ürün var.');
                return;
            }
            if ((float) $item->adet > (float) $item->product->stok_miktari) {
                $this->dispatch('swal', icon: 'warning', title: 'Yetersiz stok', text: $item->product->stok_adi.' için stok yetersiz.');
                return;
            }
        }

        DB::transaction(function () use ($items) {
            $toplam = 0;
            $kdvToplam = 0;

            foreach ($items as $item) {
                $product = Product::whereKey($item->product_id)->lockForUpdate()->first();
                if (! $product || (float) $item->adet > (float) $product->stok_miktari) {
                    throw new \RuntimeException('Stok yetersiz: '.$item->product->stok_kodu);
                }

                $satir = (float) $item->adet * (float) $product->fiyat1;
                $kdv = $satir * ((float) $product->kdv_orani / 100);
                $toplam += $satir;
                $kdvToplam += $kdv;
                $product->decrement('stok_miktari', (float) $item->adet);
            }

            $order = Order::create([
                'siparis_no' => 'SP'.now()->format('ymdHis').auth()->id(),
                'user_id' => auth()->id(),
                'toplam' => $toplam,
                'kdv_toplam' => $kdvToplam,
                'genel_toplam' => $toplam + $kdvToplam,
                'durum' => 'bekliyor',
            ]);

            foreach ($items as $item) {
                $satir = (float) $item->adet * (float) $item->product->fiyat1;
                OrderItem::create([
                    'order_id' => $order->id,
                    'product_id' => $item->product_id,
                    'stok_kodu' => $item->product->stok_kodu,
                    'stok_adi' => $item->product->stok_adi,
                    'adet' => $item->adet,
                    'birim_fiyat' => $item->product->fiyat1,
                    'kdv_orani' => $item->product->kdv_orani,
                    'toplam' => $satir,
                ]);
            }

            $user = auth()->user();
            $yeniBakiye = (float) $user->bakiye + (float) $order->genel_toplam;
            $user->update(['bakiye' => $yeniBakiye]);

            CariHareket::create([
                'user_id' => $user->id,
                'tarih' => now()->toDateString(),
                'belge_no' => $order->siparis_no,
                'aciklama' => 'Sipariş: '.$order->siparis_no,
                'tur' => 'borc',
                'borc' => $order->genel_toplam,
                'alacak' => 0,
                'bakiye' => $yeniBakiye,
            ]);

            CartItem::where('user_id', auth()->id())->where('secili', true)->delete();
        });

        $this->dispatch('cart-updated');
        $this->dispatch('swal', icon: 'success', title: 'Sipariş tamamlandı', text: 'Siparişiniz başarıyla oluşturuldu.');
        $this->redirect('/siparisgecmisi');
    }

    public function with(): array
    {
        $items = CartItem::with('product')->where('user_id', auth()->id())->get()
            ->filter(fn ($i) => $i->product !== null)->values();
        $secili = $items->where('secili', true);
        $araToplam = $secili->sum(fn ($i) => (float) $i->adet * (float) $i->product->fiyat1);
        $kdv = $secili->sum(fn ($i) => (float) $i->adet * (float) $i->product->fiyat1 * ((float) $i->product->kdv_orani / 100));

        return ['items' => $items, 'araToplam' => $araToplam, 'kdv' => $kdv, 'genelToplam' => $araToplam + $kdv];
    }
};
?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <h1 class="page-title">Sepetim</h1>
        <div class="d-flex flex-wrap gap-2 mb-3">
            <button class="btn btn-sm btn-outline-secondary" wire:click="tumunuSec">Tümünü Seç</button>
            <button class="btn btn-sm btn-outline-secondary" wire:click="secimleriKaldir">Seçimleri Kaldır</button>
            <button class="btn btn-sm btn-outline-danger" wire:click="secilenleriSil" wire:confirm="Seçilenler silinsin mi?">Seçilenleri Sil</button>
            <button class="btn btn-sm btn-danger" wire:click="bosalt" wire:confirm="Sepet tamamen boşaltılsın mı?">Sepeti Boşalt</button>
        </div>
        <div class="row g-4">
            <div class="col-lg-8">
                <div class="table-panel">
                    @forelse($items as $item)
                        <div class="d-flex align-items-center gap-3 border-bottom py-3">
                            <input type="checkbox" class="form-check-input" @checked($item->secili) wire:click="toggleSecili({{ $item->id }})">
                            <img src="{{ $item->product->gorsel_url }}" width="64" height="64" class="rounded border" alt="">
                            <div class="flex-grow-1">
                                <div class="small text-muted">{{ $item->product->stok_kodu }}</div>
                                <a href="{{ url('/stok/'.$item->product->stok_kodu) }}" class="fw-semibold text-dark">{{ $item->product->stok_adi }}</a>
                                <div class="fiyat">{{ number_format($item->product->fiyat1, 2, ',', '.') }} ₺</div>
                            </div>
                            <input type="number" class="form-control" style="width:80px" value="{{ $item->adet }}" wire:change="updateAdet({{ $item->id }}, $event.target.value)">
                            <div class="fw-bold" style="min-width:100px;text-align:right">{{ number_format($item->satir_toplam, 2, ',', '.') }} ₺</div>
                            <button class="btn btn-sm btn-outline-danger" wire:click="sil({{ $item->id }})"><i class="fas fa-trash"></i></button>
                        </div>
                    @empty
                        <div class="text-center text-muted py-5">Sepetiniz boş.</div>
                    @endforelse
                </div>
            </div>
            <div class="col-lg-4">
                <div class="cart-summary">
                    <h5>Sipariş Özeti</h5>
                    <div class="d-flex justify-content-between mb-2"><span>Ara Toplam</span><strong>{{ number_format($araToplam, 2, ',', '.') }} ₺</strong></div>
                    <div class="d-flex justify-content-between mb-2"><span>KDV</span><strong>{{ number_format($kdv, 2, ',', '.') }} ₺</strong></div>
                    <hr>
                    <div class="d-flex justify-content-between mb-3"><span>Genel Toplam</span><strong class="fiyat">{{ number_format($genelToplam, 2, ',', '.') }} ₺</strong></div>
                    <button class="btn w-100 text-white" style="background:#c2410c" wire:click="tamamla" @disabled($items->where('secili', true)->isEmpty())>Siparişi Tamamla</button>
                </div>
            </div>
        </div>
    </div>
</div>
