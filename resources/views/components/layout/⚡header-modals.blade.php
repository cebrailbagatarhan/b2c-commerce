<?php

use App\Models\BankAccount;
use App\Models\CreditCardRate;
use App\Models\UserCari;
use Livewire\Component;

new class extends Component
{
    public ?int $selectedCari = null;

    public function mount(): void
    {
        $current = UserCari::where('user_id', auth()->id())
            ->where('cari_kodu', auth()->user()->cari_kodu)->value('id');
        $this->selectedCari = $current ?: UserCari::where('user_id', auth()->id())->value('id');
    }

    public function cariSecKontrol(): void
    {
        $cari = UserCari::where('user_id', auth()->id())->where('id', $this->selectedCari)->first();
        if ($cari) {
            $user = auth()->user();
            $user->update(['cari_kodu' => $cari->cari_kodu, 'unvan' => $cari->unvan]);
            $this->dispatch('swal', icon: 'success', title: 'Cari seçildi', text: $cari->unvan, timer: 1500);
        }
    }

    public function with(): array
    {
        return [
            'cariler' => UserCari::where('user_id', auth()->id())->where('aktif', true)->get(),
            'oranlar' => CreditCardRate::all(),
            'hesaplar' => BankAccount::where('aktif', true)->get(),
        ];
    }
};
?>

<div>
    <div class="modal fade" id="cariSecModal" tabindex="-1">
        <div class="modal-dialog"><div class="modal-content">
            <form wire:submit.prevent="cariSecKontrol">
                <div class="modal-header"><h5 class="modal-title">Cari Seçim</h5><button type="button" class="btn-close" data-bs-dismiss="modal"></button></div>
                <div class="modal-body">
                    @forelse($cariler as $cari)
                        <div class="form-check mb-2">
                            <input class="form-check-input" type="radio" wire:model="selectedCari" value="{{ $cari->id }}" id="cari{{ $cari->id }}">
                            <label class="form-check-label" for="cari{{ $cari->id }}"><strong>{{ $cari->cari_kodu }}</strong> — {{ $cari->unvan }}</label>
                        </div>
                    @empty
                        <p class="text-muted mb-0">Ek cari hesabınız yok.</p>
                    @endforelse
                </div>
                <div class="modal-footer">
                    <button type="button" class="btn btn-secondary" data-bs-dismiss="modal">Kapat</button>
                    <button type="submit" class="btn btn-primary" style="background:#0c4a6e;border:none" data-bs-dismiss="modal">Seç</button>
                </div>
            </form>
        </div></div>
    </div>

    <div class="modal fade" id="oranlarModal" tabindex="-1">
        <div class="modal-dialog modal-xl"><div class="modal-content">
            <div class="modal-header"><h5 class="modal-title">Kredi Kartı Oranları</h5><button type="button" class="btn-close" data-bs-dismiss="modal"></button></div>
            <div class="modal-body table-responsive">
                <table class="table table-sm table-striped">
                    <thead><tr><th>Banka</th>@for($i = 2; $i <= 9; $i++)<th class="text-center">{{ $i }}</th>@endfor</tr></thead>
                    <tbody>
                    @foreach($oranlar as $oran)
                        <tr><td>{{ $oran->banka }}</td>@for($i = 2; $i <= 9; $i++)<td class="text-center">%{{ number_format($oran->{'taksit_'.$i}, 2) }}</td>@endfor</tr>
                    @endforeach
                    </tbody>
                </table>
            </div>
        </div></div>
    </div>

    <div class="modal fade" id="hesaplarModal" tabindex="-1">
        <div class="modal-dialog modal-lg"><div class="modal-content">
            <div class="modal-header"><h5 class="modal-title">Banka Hesapları</h5><button type="button" class="btn-close" data-bs-dismiss="modal"></button></div>
            <div class="modal-body">
                @foreach($hesaplar as $hesap)
                    <div class="border rounded p-3 mb-2">
                        <div class="fw-bold">{{ $hesap->banka_adi }}</div>
                        <div>{{ $hesap->hesap_adi }}</div>
                        <div class="font-monospace">{{ $hesap->iban }}</div>
                        @if($hesap->sube)<div class="small text-muted">Şube: {{ $hesap->sube }}</div>@endif
                    </div>
                @endforeach
            </div>
        </div></div>
    </div>
</div>
