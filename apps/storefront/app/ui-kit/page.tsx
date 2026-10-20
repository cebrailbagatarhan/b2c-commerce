"use client";

import { brand } from "@29harf/ui/brand";
import { useState } from "react";
import { BrandLogo, Button, Drawer, Header, Modal, ProductCard, TextInput } from "@29harf/ui";

export default function UiKitPage() {
  const [modalOpen, setModalOpen] = useState(false);
  const [drawerOpen, setDrawerOpen] = useState(false);

  return (
    <>
      <Header />
      <main id="main-content" className="ui-kit">
        <section className="ui-kit__hero">
          <span className="ui-kit__kicker">{brand.name} Design System · N02</span>
          <h1>Ürün keşfini hızlandıran, sakin ve erişilebilir bir mağaza dili.</h1>
          <p>Bu galeri tasarım token'larını ve temel bileşenleri masaüstü/mobil kabulü için tek yüzeyde gösterir.</p>
          <div className="ui-kit__actions">
            <Button size="lg" onClick={() => setModalOpen(true)}>Modalı aç</Button>
            <Button size="lg" variant="secondary" onClick={() => setDrawerOpen(true)}>Drawer'ı aç</Button>
          </div>
        </section>

        <section className="ui-kit__section" aria-labelledby="brand-title">
          <div className="ui-kit__section-heading">
            <span>01</span><div><h2 id="brand-title">Marka ve renk</h2><p>Baş harflerden üretilen geçici marka işareti ve mavi–mor marka paleti.</p></div>
          </div>
          <div className="ui-kit__brand-panel"><BrandLogo /><BrandLogo compact /></div>
          <div className="ui-kit__swatches">
            <div><span style={{ background: "#382778" }} /><strong>Brand 900</strong><code>#382778</code></div>
            <div><span style={{ background: "#5140b8" }} /><strong>Brand 700</strong><code>#5140B8</code></div>
            <div><span style={{ background: "#8e279c" }} /><strong>Accent 700</strong><code>#8E279C</code></div>
            <div><span style={{ background: "#f7f7fc" }} /><strong>Canvas</strong><code>#F7F7FC</code></div>
          </div>
        </section>

        <section className="ui-kit__section" aria-labelledby="type-title">
          <div className="ui-kit__section-heading">
            <span>02</span><div><h2 id="type-title">Tipografi ve boşluk</h2><p>Sistem fontu, güçlü başlık ve rahat okuma ritmi.</p></div>
          </div>
          <div className="ui-kit__type-grid">
            <div><span>Display</span><strong className="ui-kit__display">İhtiyacın olanı kolayca bul.</strong></div>
            <div><span>Heading</span><strong className="ui-kit__heading">Günün öne çıkanları</strong></div>
            <div><span>Body</span><p>Ürün bilgisi önce anlaşılır, sonra ayrıntılı olmalı. Fiyat ve ana aksiyon görsel hiyerarşide kaybolmaz.</p></div>
          </div>
        </section>

        <section className="ui-kit__section" aria-labelledby="control-title">
          <div className="ui-kit__section-heading">
            <span>03</span><div><h2 id="control-title">Kontroller</h2><p>Focus görünür; hata metni input ile bağlı.</p></div>
          </div>
          <div className="ui-kit__controls">
            <Button>Birincil buton</Button>
            <Button variant="secondary">İkincil buton</Button>
            <Button variant="ghost">Hayalet buton</Button>
            <TextInput label="E-posta" type="email" placeholder="ornek@example.com" hint="Sipariş bilgilendirmeleri için kullanılır." />
            <TextInput label="Kupon kodu" defaultValue="GEÇERSİZ" error="Bu kod şu anda kullanılamıyor." />
          </div>
        </section>

        <section className="ui-kit__section" aria-labelledby="card-title">
          <div className="ui-kit__section-heading">
            <span>04</span><div><h2 id="card-title">Ürün kartı</h2><p>Marka, başlık, puan, fiyat ve CTA aynı ritimde.</p></div>
          </div>
          <div className="ui-kit__cards">
            <ProductCard brand="Örnek Seçkisi" title="Demo ürün kartı — kategori yerleşimi örneği" rating="4.8" price="1.249,90 TL" previousPrice="1.499,90 TL" badge="Örnek" />
            <ProductCard brand="Örnek Seçkisi" title="İkinci örnek ürün — uzun başlık davranışı" rating="4.6" price="849,00 TL" />
          </div>
        </section>

        <section className="ui-kit__section" aria-labelledby="overlay-title">
          <div className="ui-kit__section-heading">
            <span>05</span><div><h2 id="overlay-title">Modal ve drawer</h2><p>Native dialog odak sınırı, Escape ve klavye etkileşimi sağlar.</p></div>
          </div>
          <div className="ui-kit__actions">
            <Button onClick={() => setModalOpen(true)}>Modalı aç</Button>
            <Button variant="secondary" onClick={() => setDrawerOpen(true)}>Drawer'ı aç</Button>
          </div>
        </section>
      </main>

      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title="Sepete ekleme onayı" description="Bu yalnız tasarım sistemi etkileşim örneğidir.">
        <p>Gerçek sepet işlemi N11 kapsamında backend kurallarıyla uygulanacak.</p>
        <div className="ui-kit__actions"><Button onClick={() => setModalOpen(false)}>Tamam</Button><Button variant="ghost" onClick={() => setModalOpen(false)}>Vazgeç</Button></div>
      </Modal>

      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title="Filtreler" description="Mobil drawer etkileşimi örneği">
        <TextInput label="Marka ara" placeholder="Marka adı" />
        <div className="ui-kit__actions"><Button onClick={() => setDrawerOpen(false)}>Uygula</Button></div>
      </Drawer>
    </>
  );
}
