"use client";

export default function PanelError({ reset }: { reset: () => void }) {
  return <section className="admin-section admin-page-state"><h1>Sayfa açılamadı</h1><p role="alert">Lütfen tekrar deneyin.</p><button type="button" className="primary-action" onClick={reset}>Tekrar dene</button></section>;
}
