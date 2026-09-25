"use client";

import { Button } from "@29harf/ui";

export default function CategoryError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return (
    <main className="catalog-state">
      <span>Bir şey ters gitti</span>
      <h1>Kategori şu anda görüntülenemiyor.</h1>
      <p>Demo hata durumu kontrollü biçimde gösteriliyor.</p>
      <Button onClick={reset}>Tekrar dene</Button>
      <a href="/">Ana sayfaya dön</a>
    </main>
  );
}
