<?php

use App\Models\CartItem;
use Livewire\Attributes\On;
use Livewire\Component;

new class extends Component
{
    public float $count = 0;

    public function mount(): void
    {
        $this->refreshCount();
    }

    #[On('cart-updated')]
    public function refreshCount(): void
    {
        $this->count = (float) CartItem::where('user_id', auth()->id())->sum('adet');
    }
};
?>

<a href="{{ url('/sepetim') }}" class="btn btn-cart position-relative">
    <i class="fas fa-shopping-cart"></i>
    <span>Sepetim</span>
    @if($count > 0)
        <span class="cart-badge">{{ (int) $count }}</span>
    @endif
</a>
