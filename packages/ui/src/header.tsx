"use client";

import { useState } from "react";
import { BrandLogo } from "./brand-logo";
import { Button } from "./button";
import { Drawer } from "./dialog";
import { CartIcon, HeartIcon, MenuIcon, SearchIcon, UserIcon } from "./icons";

export type HeaderLink = { label: string; href: string };

export type HeaderProps = {
  categories?: HeaderLink[];
};

const defaults: HeaderLink[] = [
  { label: "Elektronik", href: "#elektronik" },
  { label: "Ev & Yaşam", href: "#ev-yasam" },
  { label: "Kırtasiye", href: "#kirtasiye" },
  { label: "Kişisel Bakım", href: "#bakim" },
  { label: "Anne & Çocuk", href: "#anne-cocuk" },
  { label: "Spor", href: "#spor" },
];

export function Header({ categories = defaults }: HeaderProps) {
  const [menuOpen, setMenuOpen] = useState(false);

  return (
    <>
      <a className="h29-skip-link" href="#main-content">İçeriğe geç</a>
      <header className="h29-header">
        <div className="h29-header__main">
          <button className="h29-icon-button h29-header__menu" aria-label="Kategorileri aç" aria-haspopup="dialog" aria-expanded={menuOpen} onClick={() => setMenuOpen(true)}>
            <MenuIcon />
          </button>
          <a className="h29-header__brand" href="/" aria-label="29 Harf AVM ana sayfa">
            <BrandLogo />
          </a>
          <label className="h29-search">
            <span className="h29-visually-hidden">Ürün, kategori veya marka ara</span>
            <SearchIcon />
            <input type="search" placeholder="Ürün, kategori veya marka ara" />
          </label>
          <nav className="h29-header__actions" aria-label="Hesap işlemleri">
            <a href="#hesabim"><UserIcon /><span>Hesabım</span></a>
            <a href="#favoriler"><HeartIcon /><span>Favoriler</span></a>
            <a href="#sepet"><CartIcon /><span>Sepet</span></a>
          </nav>
        </div>
        <nav className="h29-header__categories" aria-label="Ana kategoriler">
          {categories.map((item) => <a href={item.href} key={item.label}>{item.label}</a>)}
        </nav>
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
