<header class="site-header">
    <div class="top-bar">
        <div class="container-fluid px-3 px-lg-4">
            <div class="d-flex justify-content-between align-items-center flex-wrap gap-2 py-1">
                <div class="top-contacts small">
                    <a href="tel:02422436003"><i class="fas fa-phone-alt me-1"></i> 0 242 243 60 03</a>
                    <span class="mx-2 text-muted">|</span>
                    <a href="mailto:coskunspot@hotmail.com"><i class="fas fa-envelope me-1"></i> coskunspot@hotmail.com</a>
                </div>
                <div class="top-actions small d-flex gap-3 align-items-center">
                    <a href="{{ url('/kataloglar') }}"><i class="fas fa-book me-1"></i> Kataloglar</a>
                    <div class="dropdown">
                        <a href="#" class="dropdown-toggle" data-bs-toggle="dropdown">
                            <i class="fas fa-user me-1"></i> {{ auth()->user()->unvan ?? auth()->user()->name }}
                        </a>
                        <ul class="dropdown-menu dropdown-menu-end">
                            <li><a class="dropdown-item" href="{{ url('/siparisgecmisi') }}">Sipariş Geçmişi</a></li>
                            <li><a class="dropdown-item" href="{{ url('/cariekstre') }}">Cari Ekstre</a></li>
                            <li><a class="dropdown-item" href="{{ url('/odemelerim') }}">Ödemelerim</a></li>
                            <li><hr class="dropdown-divider"></li>
                            <li><a class="dropdown-item" href="#" data-bs-toggle="modal" data-bs-target="#cariSecModal">Cari Seçim</a></li>
                            <li><a class="dropdown-item" href="#" data-bs-toggle="modal" data-bs-target="#oranlarModal">Kredi Kartı Oranları</a></li>
                            <li><a class="dropdown-item" href="#" data-bs-toggle="modal" data-bs-target="#hesaplarModal">Banka Hesapları</a></li>
                            @if(auth()->user()->is_admin)
                                <li><hr class="dropdown-divider"></li>
                                <li><a class="dropdown-item" href="{{ url('/_netrakod') }}"><i class="fas fa-cog me-1"></i> Yönetim Paneli</a></li>
                            @endif
                            <li><hr class="dropdown-divider"></li>
                            <li>
                                <form method="POST" action="{{ url('/cikis') }}">
                                    @csrf
                                    <button class="dropdown-item text-danger" type="submit">Çıkış Yap</button>
                                </form>
                            </li>
                        </ul>
                    </div>
                </div>
            </div>
        </div>
    </div>

    <div class="main-nav">
        <div class="container-fluid px-3 px-lg-4">
            <div class="d-flex align-items-center gap-3 py-2">
                <a href="{{ url('/') }}" class="brand-logo">
                    <img src="{{ asset('dist/img/logo.svg') }}" alt="29 Harf Avm B2B" height="48">
                    <span class="brand-text">29 HARF AVM</span>
                </a>

                <form action="{{ url('/ara') }}" method="GET" class="search-form flex-grow-1">
                    <div class="input-group">
                        <input type="text" name="q" class="form-control" placeholder="Ürün ara (stok kodu, barkod, ürün adı)..." value="{{ request('q') }}">
                        <button class="btn btn-search" type="submit"><i class="fas fa-search"></i></button>
                    </div>
                </form>

                <div class="nav-quick d-flex gap-2 align-items-center">
                    <a href="{{ url('/yeni') }}" class="btn btn-outline-nav btn-sm d-none d-xl-inline-flex">Yeni Ürünler</a>
                    <a href="{{ url('/yenialim') }}" class="btn btn-outline-nav btn-sm d-none d-xl-inline-flex">Yeni Alımlar</a>
                    <a href="{{ url('/kampanyalar') }}" class="btn btn-outline-nav btn-sm d-none d-lg-inline-flex">Kampanyalar</a>
                    <livewire:layout.cart-badge />
                </div>
            </div>
        </div>
    </div>

    <nav class="category-nav">
        <div class="container-fluid px-3 px-lg-4">
            <ul class="nav category-menu">
                @foreach($navCategories ?? [] as $cat)
                    <li class="nav-item dropdown">
                        <a class="nav-link dropdown-toggle" href="#" role="button" data-bs-toggle="dropdown" aria-expanded="false">
                            {{ $cat->name }}
                        </a>
                        <ul class="dropdown-menu mega-menu">
                            <li>
                                <a class="dropdown-item fw-semibold" href="{{ url('/kategori/'.$cat->slug) }}">
                                    Tümü — {{ $cat->name }}
                                </a>
                            </li>
                            @if($cat->children->count())
                                <li><hr class="dropdown-divider"></li>
                                @foreach($cat->children as $child)
                                    <li>
                                        <a class="dropdown-item" href="{{ url('/kategori/'.$cat->slug.'/'.$child->slug) }}">
                                            {{ $child->name }}
                                        </a>
                                    </li>
                                @endforeach
                            @endif
                        </ul>
                    </li>
                @endforeach
            </ul>
        </div>
    </nav>
</header>
