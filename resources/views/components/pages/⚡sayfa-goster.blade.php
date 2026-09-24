<?php

use App\Models\Page;
use Livewire\Attributes\Layout;
use Livewire\Component;

new #[Layout('layouts::app')] class extends Component
{
    public Page $page;

    public function mount(int $id): void
    {
        $this->page = Page::findOrFail($id);
    }

    public function rendering($view): void
    {
        $view->title($this->page->baslik.' - 29 Harf Avm B2B');
    }
};?>

<div class="page-wrap">
    <div class="container-fluid px-3 px-lg-4">
        <div class="table-panel" style="max-width:900px">
            <h1 class="page-title">{{ $page->baslik }}</h1>
            <div class="page-content">{!! nl2br(e($page->icerik)) !!}</div>
        </div>
    </div>
</div>
