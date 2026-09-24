<?php

use App\Models\Order;
use App\Models\Product;
use App\Models\User;
use Illuminate\Support\Facades\Artisan;
use Illuminate\Support\Facades\Auth;
use Livewire\Attributes\Layout;
use Livewire\Attributes\Title;
use Livewire\Component;
use Livewire\WithPagination;

new #[Layout('layouts::admin')] #[Title('Netrakod Panel')] class extends Component
{
    use WithPagination;

    public string $tab = 'dashboard';
    public string $search = '';

    public function setTab(string $tab): void
    {
        $this->tab = $tab;
        $this->resetPage();
    }

    public function clearCache(): void
    {
        Artisan::call('optimize:clear');
        $this->dispatch('swal', icon: 'success', title: 'Cache temizlendi', timer: 1500);
    }

    public function cikis(): void
    {
        Auth::logout();
        session()->invalidate();
        session()->regenerateToken();
        $this->redirect('/giris');
    }

    public function with(): array
    {
        $data = [
            'stats' => [
                'urun' => Product::count(),
                'musteri' => User::where('is_admin', false)->count(),
                'siparis' => Order::count(),
                'bekleyen' => Order::where('durum', 'bekliyor')->count(),
            ],
        ];

        if ($this->tab === 'urunler') {
            $q = Product::query();
            if ($this->search) {
                $term = '%'.$this->search.'%';
                $q->where(fn ($x) => $x->where('stok_adi', 'like', $term)->orWhere('stok_kodu', 'like', $term));
            }
            $data['urunler'] = $q->latest()->paginate(20);
        }

        if ($this->tab === 'siparisler') {
            $data['siparisler'] = Order::with('user')->latest()->paginate(20);
        }

        if ($this->tab === 'cariler') {
            $data['cariler'] = User::where('is_admin', false)->orderBy('cari_kodu')->paginate(20);
        }

        return $data;
    }
};
?>

<div class="admin-shell">
    <aside class="admin-side">
        <div class="mb-4">
            <strong>Netrakod ERP</strong>
            <div class="small text-white-50">Yönetim Paneli</div>
        </div>
        <a href="#" class="{{ $tab === 'dashboard' ? 'active' : '' }}" wire:click.prevent="setTab('dashboard')">Dashboard</a>
        <a href="#" class="{{ $tab === 'urunler' ? 'active' : '' }}" wire:click.prevent="setTab('urunler')">Ürünler / Stok</a>
        <a href="#" class="{{ $tab === 'siparisler' ? 'active' : '' }}" wire:click.prevent="setTab('siparisler')">Siparişler</a>
        <a href="#" class="{{ $tab === 'cariler' ? 'active' : '' }}" wire:click.prevent="setTab('cariler')">Cariler</a>
        <hr class="border-secondary">
        <a href="{{ url('/') }}">Siteye Dön</a>
        <a href="#" wire:click.prevent="clearCache">Cache Temizle</a>
        <form method="POST" action="{{ url('/_netrakod/cikis') }}" class="mt-2">
            @csrf
            <button type="submit" class="btn btn-link text-danger p-0 text-decoration-none">Çıkış</button>
        </form>
    </aside>

    <main class="admin-main">
        @if($tab === 'dashboard')
            <h1 class="h3 mb-4">Dashboard</h1>
            <div class="row g-3">
                <div class="col-md-3"><div class="table-panel text-center"><div class="text-muted">Ürün</div><div class="display-6">{{ $stats['urun'] }}</div></div></div>
                <div class="col-md-3"><div class="table-panel text-center"><div class="text-muted">Cari</div><div class="display-6">{{ $stats['musteri'] }}</div></div></div>
                <div class="col-md-3"><div class="table-panel text-center"><div class="text-muted">Sipariş</div><div class="display-6">{{ $stats['siparis'] }}</div></div></div>
                <div class="col-md-3"><div class="table-panel text-center"><div class="text-muted">Bekleyen</div><div class="display-6">{{ $stats['bekleyen'] }}</div></div></div>
            </div>
        @endif

        @if($tab === 'urunler')
            <div class="d-flex justify-content-between mb-3">
                <h1 class="h3 mb-0">Ürünler</h1>
                <input type="text" class="form-control" style="max-width:280px" placeholder="Ara..." wire:model.live.debounce.300ms="search">
            </div>
            <div class="table-panel table-responsive">
                <table class="table table-sm">
                    <thead><tr><th>Kod</th><th>Ad</th><th>Kategori</th><th>Fiyat</th><th>Stok</th></tr></thead>
                    <tbody>
                        @foreach($urunler as $u)
                            <tr>
                                <td>{{ $u->stok_kodu }}</td>
                                <td>{{ $u->stok_adi }}</td>
                                <td>{{ $u->kategori1 }} / {{ $u->kategori2 }}</td>
                                <td>{{ number_format($u->fiyat1, 2, ',', '.') }} ₺</td>
                                <td>{{ $u->stok_miktari }}</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
                {{ $urunler->links() }}
            </div>
        @endif

        @if($tab === 'siparisler')
            <h1 class="h3 mb-3">Siparişler</h1>
            <div class="table-panel table-responsive">
                <table class="table table-sm">
                    <thead><tr><th>No</th><th>Cari</th><th>Tarih</th><th>Durum</th><th class="text-end">Toplam</th></tr></thead>
                    <tbody>
                        @foreach($siparisler as $s)
                            <tr>
                                <td>{{ $s->siparis_no }}</td>
                                <td>{{ $s->user->cari_kodu }} - {{ $s->user->unvan }}</td>
                                <td>{{ $s->created_at->format('d.m.Y H:i') }}</td>
                                <td>{{ $s->durum }}</td>
                                <td class="text-end">{{ number_format($s->genel_toplam, 2, ',', '.') }} ₺</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
                {{ $siparisler->links() }}
            </div>
        @endif

        @if($tab === 'cariler')
            <h1 class="h3 mb-3">Cariler</h1>
            <div class="table-panel table-responsive">
                <table class="table table-sm">
                    <thead><tr><th>Cari Kodu</th><th>Ünvan</th><th>Telefon</th><th class="text-end">Bakiye</th></tr></thead>
                    <tbody>
                        @foreach($cariler as $c)
                            <tr>
                                <td>{{ $c->cari_kodu }}</td>
                                <td>{{ $c->unvan }}</td>
                                <td>{{ $c->telefon }}</td>
                                <td class="text-end">{{ number_format($c->bakiye, 2, ',', '.') }} ₺</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
                {{ $cariler->links() }}
            </div>
        @endif
    </main>
</div>
