"use client";
export default function DiscoveryError({ reset }: { reset: () => void }) { return <main className="discovery-page"><h1>Koleksiyonlar yüklenemedi</h1><p role="alert">Lütfen tekrar deneyin.</p><button onClick={reset}>Tekrar dene</button><p><a href="/">Ana sayfaya dön</a></p></main>; }
