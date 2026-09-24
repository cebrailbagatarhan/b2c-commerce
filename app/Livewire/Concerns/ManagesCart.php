<?php

namespace App\Livewire\Concerns;

use App\Models\CartItem;
use App\Models\Favorite;
use App\Models\Product;

trait ManagesCart
{
    public array $favorites = [];

    public function loadFavorites(): void
    {
        $this->favorites = auth()->user()?->favoriteProductIds() ?? [];
    }

    public function sepeteAt(int $productId, $adet = 1): void
    {
        $product = Product::aktif()->findOrFail($productId);
        $adet = max((float) ($product->min_satis ?: 1), (float) $adet);

        if ($product->max_satis) {
            $adet = min($adet, (float) $product->max_satis);
        }

        if ((float) $product->stok_miktari <= 0) {
            $this->dispatch('swal', icon: 'warning', title: 'Stok yok', timer: 1600);

            return;
        }

        $adet = min($adet, (float) $product->stok_miktari);

        $item = CartItem::firstOrNew([
            'user_id' => auth()->id(),
            'product_id' => $product->id,
        ]);

        $yeni = ($item->exists ? (float) $item->adet : 0) + $adet;
        $item->adet = min($yeni, (float) $product->stok_miktari);
        $item->secili = true;
        $item->save();

        $this->dispatch('swal', icon: 'success', title: 'Sepete eklendi', timer: 1400);
        $this->dispatch('cart-updated');
    }

    public function favoriEkle(int $productId): void
    {
        $existing = Favorite::where('user_id', auth()->id())
            ->where('product_id', $productId)
            ->first();

        if ($existing) {
            $existing->delete();
            $this->favorites = array_values(array_diff($this->favorites, [$productId]));
            $this->dispatch('swal', icon: 'info', title: 'Favorilerden çıkarıldı', timer: 1200);
        } else {
            Favorite::create([
                'user_id' => auth()->id(),
                'product_id' => $productId,
            ]);
            $this->favorites[] = $productId;
            $this->dispatch('swal', icon: 'success', title: 'Favorilere eklendi', timer: 1200);
        }
    }

    public function isFavorite(int $productId): bool
    {
        return in_array($productId, $this->favorites, true);
    }
}
