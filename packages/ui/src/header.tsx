"use client";

import { useState } from "react";
import { BrandLogo } from "./brand-logo";
import { Button } from "./button";
import { Drawer } from "./dialog";
import { CartIcon, HeartIcon, MenuIcon, SearchIcon, UserIcon } from "./icons";

export type HeaderLink = { label: string; href: string };

export type HeaderProps = {
  categories?: HeaderLink[];
  cartCount?: number;
};

const defaults: HeaderLink[] = [
  { label: "Elektronik", href: "/kategori/elektronik" },
  { label: "Bilgisayar & Aksesuar", href: "/kategori/bilgisayar-aksesuar" },
  { label: "Telefon & Aksesuar", href: "/kategori/telefon-aksesuar" },
  { label: "Ev & Yaşam", href: "/kategori/ev-yasam" },
  { label: "Mutfak", href: "/kategori/mutfak" },
  { label: "Kırtasiye", href: "/kategori/kirtasiye" },
  { label: "Ofis", href: "/kategori/ofis" },
  { label: "Kişisel Bakım", href: "/kategori/kisisel-bakim" },
  { label: "Anne & Çocuk", href: "/kategori/anne-cocuk" },
  { label: "Spor & Outdoor", href: "/kategori/spor-outdoor" },
  { label: "Çanta & Seyahat", href: "/kategori/canta-seyahat" },
  { label: "Hobi & Oyun", href: "/kategori/hobi-oyun" },
  { label: "Kitap", href: "/kategori/kitap" },
  { label: "Pet Shop", href: "/kategori/pet-shop" },
];

export function Header({ categories = defaults, cartCount = 0 }: HeaderProps) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [megaOpen, setMegaOpen] = useState(false);

  return (
    <>
      <a className="h29-skip-link" href="#main-content">İçeriğe geç</a>
      <header className="h29-header">
        <div className="h29-header__utility">
          <div><span>29 Harf AVM</span><nav aria-label="Yardımcı bağlantılar"><a href="/yardim">Yardım</a><a href="/siparis-takip">Sipariş Takibi</a></nav></div>
        </div>
        <div className="h29-header__main">
          <button className="h29-icon-button h29-header__menu" aria-label="Kategorileri aç" aria-haspopup="dialog" aria-expanded={menuOpen} onClick={() => setMenuOpen(true)}>
            <MenuIcon />
          </button>
          <a className="h29-header__brand" href="/" aria-label="29 Harf AVM ana sayfa">
            <BrandLogo />
          </a>
          <form className="h29-search" action="/arama" method="get" role="search">
            <label className="h29-visually-hidden" htmlFor="h29-global-search">Ürün, kategori veya marka ara</label>
            <input id="h29-global-search" name="q" type="search" placeholder="Ürün, kategori veya marka ara" />
            <button type="submit" aria-label="Ara"><SearchIcon /></button>
          </form>
          <nav className="h29-header__actions" aria-label="Hesap işlemleri">
            <a href="/hesabim" aria-label="Hesabım"><UserIcon /><span><small>Giriş / hesap</small>Hesabım</span></a>
            <a href="/hesabim#favoriler" aria-label="Favoriler"><HeartIcon /><span><small>Listelerim</small>Favoriler</span></a>
            <a className="h29-header__cart" href="/sepet" aria-label={`Sepetim, ${cartCount} ürün`}><CartIcon /><span><small>Sepetim</small>{cartCount} ürün</span>{cartCount > 0 && <b className="h29-header__cart-badge" aria-label={`Sepette ${cartCount} ürün var`}>{cartCount}</b>}</a>
          </nav>
        </div>
        <div className="h29-header__nav-row">
          <nav className="h29-header__categories" aria-label="Ana kategoriler">
            <button type="button" className="h29-header__all" aria-expanded={megaOpen} aria-controls="desktop-mega-menu" onClick={() => setMegaOpen((value) => !value)}>
              <MenuIcon /> Tüm Kategoriler
            </button>
            {categories.slice(0, 7).map((item) => <a href={item.href} key={item.label}>{item.label}</a>)}
          </nav>
          {megaOpen && (
            <div className="h29-mega" id="desktop-mega-menu">
              <div>
                <span>Öne çıkan</span>
                <a href="/kategori/kirtasiye"><strong>Kırtasiye</strong><small>Defter, kalem ve çalışma alanı</small></a>
                <a href="/kategori/elektronik"><strong>Elektronik</strong><small>Kulaklık, klavye ve aksesuar</small></a>
              </div>
              <div>
                <span>Ev & yaşam</span>
                <a href="/kategori/ev-yasam"><strong>Ev & Yaşam</strong><small>Düzenleme ve aydınlatma</small></a>
                <a href="/kategori/kisisel-bakim"><strong>Kişisel Bakım</strong><small>Günlük bakım ürünleri</small></a>
              </div>
              <div>
                <span>Aile & hareket</span>
                <a href="/kategori/anne-cocuk"><strong>Anne & Çocuk</strong><small>Okul ve günlük yaşam</small></a>
                <a href="/kategori/spor-outdoor"><strong>Spor & Outdoor</strong><small>Aktif yaşam seçkisi</small></a>
              </div>
            </div>
          )}
        </div>
      </header>
      <Drawer open={menuOpen} onClose={() => setMenuOpen(false)} title="Kategoriler" description="29 Harf AVM ürün grupları">
        <nav className="h29-drawer-nav">
          {categories.map((item) => <a href={item.href} key={item.label} onClick={() => setMenuOpen(false)}>{item.label}<span aria-hidden="true">›</span></a>)}
        </nav>
        <Button variant="secondary" onClick={() => setMenuOpen(false)}>Menüyü kapat</Button>
      </Drawer>
    </>
  );
}
