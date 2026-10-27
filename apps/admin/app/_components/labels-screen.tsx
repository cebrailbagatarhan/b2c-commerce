"use client";

import { brand } from "@29harf/ui/brand";
import { useEffect, useMemo, useRef, useState } from "react";
import "../labels.css";
import { adminGet } from "../../lib/admin-client";
import { readCspNonce } from "../../lib/csp-nonce";
import { unitLabel, type SaleUnit } from "../../lib/variants";
import {
  SUPPORTED_DPI, SYMBOLOGY_LABELS, labelCss, TEMPLATES, defaultSettings, geometry, minModuleDots, pagesHtml, planPrint, printDocument,
  sanitizeSettings, templateById, testSheetHtml, MAX_LABELS,
  type LabelItem, type LabelSettings, type SymbologyChoice, type TemplateId,
} from "../../lib/barcode-labels";

type ApiLabelItem = {
  skuId: number; productId: number; productName: string; skuCode: string; barcode: string | null;
  symbology: string | null; publicPrice: number | null; currency: string; active: boolean; published: boolean;
  variantLabel?: string | null; saleUnit?: string | null; packageQuantity?: number | null;
};
type ApiLabelData = { items: ApiLabelItem[]; unknown: string[] };
type Row = { item: LabelItem; copies: number; symbology: SymbologyChoice; active: boolean };

const STORAGE_KEY = "29harf.label-settings.v1";
const MM_PX = 96 / 25.4;
const PREVIEW_PAGES = 3;

/** "Renk: Mavi, Beden: M · 12'li kutu". A plain ADET item with no options stays silent, like the storefront. */
function variantText(api: Pick<ApiLabelItem, "variantLabel" | "saleUnit" | "packageQuantity">): string {
  const pack = api.saleUnit && api.saleUnit !== "ADET" ? unitLabel(api.saleUnit as SaleUnit, api.packageQuantity ?? undefined) : "";
  return [api.variantLabel ?? "", pack].filter(Boolean).join(" · ");
}

function toRow(api: ApiLabelItem): Row {
  return {
    item: { skuId: api.skuId, productName: api.productName, skuCode: api.skuCode, barcode: api.barcode, publicPrice: api.publicPrice, variantText: variantText(api) },
    copies: 1, symbology: "AUTO", active: api.active,
  };
}

function loadSettings(): LabelSettings {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    if (stored) return sanitizeSettings(JSON.parse(stored));
  } catch { /* private mode or corrupt value: fall back to defaults */ }
  return defaultSettings();
}
function saveSettings(settings: LabelSettings) {
  try { window.localStorage.setItem(STORAGE_KEY, JSON.stringify(settings)); } catch { /* storage unavailable */ }
}

function printInFrame(html: string, title: string, geo: ReturnType<typeof geometry>) {
  const frame = document.createElement("iframe");
  frame.setAttribute("aria-hidden", "true");
  frame.setAttribute("data-label-print", "true");
  frame.style.cssText = "position:fixed;right:0;bottom:0;width:0;height:0;border:0;visibility:hidden";
  frame.srcdoc = printDocument(html, geo, title, readCspNonce());
  frame.onload = () => {
    frame.contentWindow?.focus();
    frame.contentWindow?.print();
    window.setTimeout(() => frame.remove(), 120_000);
  };
  document.body.appendChild(frame);
}

function Preview({ html, pageW, pageH, pageCount, css }: { html: string; pageW: number; pageH: number; pageCount: number; css: string }) {
  const ref = useRef<HTMLDivElement>(null);
  const [scale, setScale] = useState(1);
  // The style element is created in the browser with the page nonce (strict CSP); never during SSR.
  const [nonce, setNonce] = useState<string | null>(null);
  useEffect(() => setNonce(readCspNonce()), []);
  useEffect(() => {
    const node = ref.current;
    if (!node) return;
    const update = () => setScale(Math.min(1, (node.clientWidth || pageW * MM_PX) / (pageW * MM_PX)));
    update();
    const observer = new ResizeObserver(update);
    observer.observe(node);
    return () => observer.disconnect();
  }, [pageW]);
  return (
    <div className="label-preview" ref={ref} data-page-count={pageCount}>
      {nonce !== null && <style nonce={nonce || undefined}>{css}</style>}
      <div className="label-preview__stage" style={{ width: pageW * MM_PX * scale, height: (pageH * MM_PX + 12) * Math.max(1, Math.min(pageCount, PREVIEW_PAGES)) * scale }}>
        <div className="label-preview__pages" style={{ width: pageW * MM_PX, transform: `scale(${scale})` }} dangerouslySetInnerHTML={{ __html: html }} />
      </div>
    </div>
  );
}

export function LabelsScreen() {
  const [settings, setSettings] = useState<LabelSettings>(() => defaultSettings());
  const [loaded, setLoaded] = useState(false);
  const [rows, setRows] = useState<Row[]>([]);
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<ApiLabelItem[]>([]);
  const [searchError, setSearchError] = useState("");
  const [searching, setSearching] = useState(false);
  const [entryMessage, setEntryMessage] = useState("");
  const [pdfBusy, setPdfBusy] = useState(false);
  const [pdfError, setPdfError] = useState("");

  useEffect(() => {
    setSettings(loadSettings());
    setLoaded(true);
    // Entry points: /etiketler?ids=1,2 (product screen) or ?codes=SKU1,SKU2 (warehouse pick list).
    const params = new URLSearchParams(window.location.search);
    const ids = params.getAll("ids"); const codes = params.getAll("codes"); const productIds = params.getAll("productIds");
    if (ids.length === 0 && codes.length === 0 && productIds.length === 0) return;
    const controller = new AbortController();
    const search = new URLSearchParams();
    ids.forEach((value) => search.append("ids", value));
    codes.forEach((value) => search.append("codes", value));
    productIds.forEach((value) => search.append("productIds", value));
    void adminGet<ApiLabelData>(`labels/data?${search.toString()}`, controller.signal)
      .then((data) => {
        if (controller.signal.aborted) return;
        setRows(data.items.map(toRow));
        setEntryMessage(data.unknown.length ? `Bulunamayan SKU: ${data.unknown.join(", ")}` : "");
      })
      .catch((reason) => { if (!controller.signal.aborted) setEntryMessage(reason instanceof Error ? reason.message : "SKU bilgisi alınamadı."); });
    return () => controller.abort();
  }, []);

  useEffect(() => { if (loaded) saveSettings(settings); }, [settings, loaded]);

  useEffect(() => {
    const term = query.trim();
    if (term.length < 2) { setResults([]); setSearchError(""); setSearching(false); return; }
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      setSearching(true);
      void adminGet<ApiLabelItem[]>(`labels/skus?q=${encodeURIComponent(term)}`, controller.signal)
        .then((found) => { if (!controller.signal.aborted) { setResults(found); setSearchError(""); } })
        .catch((reason) => { if (!controller.signal.aborted) setSearchError(reason instanceof Error ? reason.message : "Arama başarısız."); })
        .finally(() => { if (!controller.signal.aborted) setSearching(false); });
    }, 250);
    return () => { window.clearTimeout(timer); controller.abort(); };
  }, [query]);

  const template = templateById(settings.templateId);
  const geo = useMemo(() => geometry(settings), [settings]);
  const plan = useMemo(() => planPrint(rows.map((row) => ({ item: row.item, copies: row.copies, symbology: row.symbology })), settings), [rows, settings]);
  const errorBySku = useMemo(() => new Map(plan.errors.map((error) => [error.skuId, error.message])), [plan.errors]);
  const generalErrors = plan.errors.filter((error) => error.skuId === 0).map((error) => error.message);
  const rendered = useMemo(() => {
    if (plan.errors.length > 0 || plan.labels.length === 0 || geo.error) return null;
    return pagesHtml(plan.labels, settings);
  }, [plan, settings, geo.error]);
  const previewHtml = useMemo(() => {
    if (!rendered) return "";
    const cut = rendered.html.split("</section>").slice(0, PREVIEW_PAGES).join("</section>");
    return cut.endsWith("</section>") ? cut : `${cut}</section>`;
  }, [rendered]);
  const test = useMemo(() => testSheetHtml(settings), [settings]);

  const update = (patch: Partial<LabelSettings>) => setSettings((current) => sanitizeSettings({ ...current, ...patch }));
  const changeTemplate = (id: TemplateId) => setSettings((current) => ({ ...defaultSettings(id), showName: current.showName, showVariant: current.showVariant, showSku: current.showSku, showCode: current.showCode, showPrice: current.showPrice, border: current.border }));

  function add(api: ApiLabelItem) {
    setRows((current) => (current.some((row) => row.item.skuId === api.skuId) ? current : [...current, toRow(api)]));
  }
  const [productBusy, setProductBusy] = useState<number | null>(null);
  async function addProduct(productId: number) {
    setProductBusy(productId); setEntryMessage("");
    try {
      const data = await adminGet<ApiLabelData>(`labels/data?productIds=${productId}`);
      setRows((current) => {
        const known = new Set(current.map((row) => row.item.skuId));
        return [...current, ...data.items.filter((entry) => !known.has(entry.skuId)).map(toRow)];
      });
      setEntryMessage(`${data.items.length} varyant listeye eklendi.`);
    } catch (reason) {
      setEntryMessage(reason instanceof Error ? reason.message : "Varyantlar alınamadı.");
    } finally { setProductBusy(null); }
  }
  function patchRow(skuId: number, patch: Partial<Row>) {
    setRows((current) => current.map((row) => (row.item.skuId === skuId ? { ...row, ...patch } : row)));
  }

  async function downloadPdf() {
    if (!rendered) return;
    setPdfBusy(true); setPdfError("");
    try {
      const { createLabelPdf } = await import("../../lib/label-pdf");
      const blob = await createLabelPdf(plan.labels, settings, `${brand.name} - Barkod etiketleri`);
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url; link.download = `etiketler-${template.id}.pdf`;
      document.body.appendChild(link); link.click(); link.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 10_000);
    } catch (reason) {
      setPdfError(reason instanceof Error ? reason.message : "PDF oluşturulamadı.");
    } finally { setPdfBusy(false); }
  }

  const canPrint = !!rendered && !pdfBusy;
  const minDots = minModuleDots(settings.dpi);

  return (
    <section className="admin-section" id="admin-labels">
      <div className="admin-section-heading">
        <div><span>Depo ve katalog</span><h1>Barkod etiketleri</h1></div>
      </div>
      <p className="admin-note">
        Etiketler doğrulanmış bir kodlayıcıyla (bwip-js) üretilir; EAN-13/EAN-8 kontrol hanesi yanlışsa basılmaz ve düzeltilmez. Fiyat, sunucudaki güncel KDV dahil vitrin fiyatıdır.
        Gerçek yazıcı ve okuyucu testi bu uygulamada yapılmadı: ilk basımda “Test sayfası” ile cetveli ve okuyucunuzu deneyin.
      </p>

      <div className="label-grid">
        <form className="admin-form" onSubmit={(event) => event.preventDefault()} aria-label="Etiket ayarları">
          <div className="admin-form__heading"><strong>Şablon ve içerik</strong><small>Ayarlar bu tarayıcıda saklanır.</small></div>
          <div className="form-grid">
            <label className="form-grid__wide"><span>Şablon</span>
              <select value={settings.templateId} onChange={(event) => changeTemplate(event.target.value as TemplateId)}>
                {TEMPLATES.map((entry) => <option key={entry.id} value={entry.id}>{entry.name}</option>)}
              </select>
            </label>
            <label><span>Yazıcı çözünürlüğü</span>
              <select value={settings.dpi} onChange={(event) => update({ dpi: Number(event.target.value) })}>
                {SUPPORTED_DPI.map((dpi) => <option key={dpi} value={dpi}>{dpi} dpi</option>)}
              </select>
            </label>
            {template.kind === "sheet" && <>
              <label><span>Yan kenar boşluğu (mm)</span><input type="number" min={0} max={40} step={0.5} value={settings.marginX} onChange={(event) => update({ marginX: Number(event.target.value) })} /></label>
              <label><span>Üst kenar boşluğu (mm)</span><input type="number" min={0} max={40} step={0.5} value={settings.marginY} onChange={(event) => update({ marginY: Number(event.target.value) })} /></label>
              <label><span>Yatay aralık (mm)</span><input type="number" min={0} max={20} step={0.5} value={settings.gapX} onChange={(event) => update({ gapX: Number(event.target.value) })} /></label>
              <label><span>Dikey aralık (mm)</span><input type="number" min={0} max={20} step={0.5} value={settings.gapY} onChange={(event) => update({ gapY: Number(event.target.value) })} /></label>
            </>}
          </div>
          <fieldset className="label-checks">
            <legend>Etikette görünsün</legend>
            <label><input type="checkbox" checked={settings.showName} onChange={(event) => update({ showName: event.target.checked })} /> Ürün adı</label>
            <label><input type="checkbox" checked={settings.showVariant} onChange={(event) => update({ showVariant: event.target.checked })} /> Varyant ve paket (renk, beden, 12&apos;li kutu)</label>
            <label><input type="checkbox" checked={settings.showSku} onChange={(event) => update({ showSku: event.target.checked })} /> SKU kodu</label>
            <label><input type="checkbox" checked={settings.showCode} onChange={(event) => update({ showCode: event.target.checked })} /> Barkod yazısı</label>
            <label><input type="checkbox" checked={settings.showPrice} onChange={(event) => update({ showPrice: event.target.checked })} /> Fiyat (KDV dahil)</label>
            <label><input type="checkbox" checked={settings.border} onChange={(event) => update({ border: event.target.checked })} /> Kesim çerçevesi</label>
          </fieldset>
          <p className="admin-note" data-testid="label-geometry">
            Etiket boyutu {geo.labelW} × {geo.labelH} mm · sayfada {geo.perPage} etiket · bar modülü en az {minDots} nokta ({Math.round((minDots * 25.4 / settings.dpi) * 1000) / 1000} mm).
          </p>
          {geo.error && <p role="alert" className="admin-alert">{geo.error}</p>}
          {geo.warnings.map((warning) => <p key={warning} role="status" className="admin-note">{warning}</p>)}
        </form>

        <div className="admin-form">
          <div className="admin-form__heading"><strong>Ürün seç</strong><small>Ad, SKU veya barkod (en az 2 karakter)</small></div>
          <label className="label-search"><span>SKU ara</span>
            <input type="search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Örn. KLM-001 veya 8690…" autoComplete="off" />
          </label>
          {searching && <p role="status">Aranıyor…</p>}
          {searchError && <p role="alert" className="admin-alert">{searchError}</p>}
          {query.trim().length >= 2 && !searching && !searchError && results.length === 0 && <p role="status">Eşleşen SKU yok.</p>}
          <ul className="label-results">
            {results.map((result) => (
              <li key={result.skuId}>
                <span><strong>{result.skuCode}</strong> · {result.productName}{variantText(result) && <><br /><small>{variantText(result)}</small></>}<br /><small>{result.barcode ?? "Barkod yok"}</small></span>
                <span className="label-result-actions">
                  <button type="button" className="table-action" onClick={() => add(result)} disabled={rows.some((row) => row.item.skuId === result.skuId)} aria-label={`Etikete ekle: ${result.skuCode}`}>Ekle</button>
                  <button type="button" className="table-action" onClick={() => void addProduct(result.productId)} disabled={productBusy !== null} aria-label={`Ürünün tüm varyantlarını ekle: ${result.productName}`}>Tüm varyantlar</button>
                </span>
              </li>
            ))}
          </ul>
        </div>
      </div>

      {entryMessage && <p role="status" className="admin-alert">{entryMessage}</p>}

      <h2>Basılacak etiketler</h2>
      {rows.length === 0 ? <p>Henüz SKU seçilmedi. Yukarıdan arayın ya da ürün ekranından “Etiket yazdır” bağlantısını kullanın.</p> : (
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>SKU</th><th>Ürün</th><th>Barkod</th><th>Kodlama</th><th>Fiyat</th><th>Adet</th><th>İşlem</th></tr></thead>
            <tbody>
              {rows.map((row) => {
                const error = errorBySku.get(row.item.skuId);
                return (
                  <tr key={row.item.skuId} data-invalid={error ? "true" : undefined}>
                    <td>{row.item.skuCode}{!row.active && <><br /><small>Pasif SKU</small></>}</td>
                    <td>{row.item.productName}{row.item.variantText && <><br /><small data-testid="label-variant">{row.item.variantText}</small></>}{error && <p role="alert" className="label-error">{error}</p>}</td>
                    <td className="label-code">{row.item.barcode ?? "—"}</td>
                    <td>
                      <select aria-label={`Kodlama: ${row.item.skuCode}`} value={row.symbology} onChange={(event) => patchRow(row.item.skuId, { symbology: event.target.value as SymbologyChoice })}>
                        <option value="AUTO">Otomatik</option>
                        {(Object.keys(SYMBOLOGY_LABELS) as (keyof typeof SYMBOLOGY_LABELS)[]).map((key) => <option key={key} value={key}>{SYMBOLOGY_LABELS[key]}</option>)}
                      </select>
                    </td>
                    <td>{row.item.publicPrice == null ? "—" : new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(row.item.publicPrice)}</td>
                    <td><input type="number" min={1} max={MAX_LABELS} inputMode="numeric" aria-label={`Adet: ${row.item.skuCode}`} className="label-copies" value={row.copies} onChange={(event) => patchRow(row.item.skuId, { copies: Math.floor(Number(event.target.value)) })} /></td>
                    <td><button type="button" className="table-action" aria-label={`Listeden çıkar: ${row.item.skuCode}`} onClick={() => setRows((current) => current.filter((entry) => entry.item.skuId !== row.item.skuId))}>Çıkar</button></td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {generalErrors.map((message) => <p key={message} role="alert" className="admin-alert">{message}</p>)}
      {plan.errors.length > 0 && <p role="alert" className="admin-alert" data-testid="label-blocked">Hatalı etiket var; düzeltilene veya listeden çıkarılana kadar yazdırma ve PDF kapalı. Hatalı barkodlar kendiliğinden düzeltilmez.</p>}

      <div className="label-actions">
        <button type="button" className="primary-action" disabled={!canPrint} onClick={() => rendered && printInFrame(rendered.html, `${brand.name} - Barkod etiketleri`, rendered.geo)}>Etiketleri yazdır</button>
        <button type="button" className="table-action" disabled={!canPrint} onClick={() => void downloadPdf()}>{pdfBusy ? "PDF hazırlanıyor…" : "PDF indir"}</button>
        <button type="button" className="table-action" disabled={!!test.error} onClick={() => printInFrame(test.html, `${brand.name} - Etiket test sayfası`, test.geo)}>Test sayfasını aç</button>
        <span className="label-count" data-testid="label-count">{plan.total} etiket · {rendered ? rendered.pageCount : 0} sayfa</span>
      </div>
      {pdfError && <p role="alert" className="admin-alert">{pdfError}</p>}

      <h2>Önizleme</h2>
      {rendered ? (
        <>
          <Preview html={previewHtml} pageW={template.pageW} pageH={template.pageH} pageCount={rendered.pageCount} css={labelCss(rendered.geo).replace(/@page\{[^}]*\}/, "")} />
          {rendered.pageCount > PREVIEW_PAGES && <p className="admin-note">İlk {PREVIEW_PAGES} sayfa gösterilir; toplam {rendered.pageCount} sayfa basılır.</p>}
        </>
      ) : <p className="admin-note">{plan.errors.length > 0 ? "Hata giderilene kadar önizleme gösterilmez." : "Önizleme için SKU ekleyin."}</p>}

      <details className="label-help">
        <summary>Yazdırma ayarları ve nokta hesabı</summary>
        <ul>
          <li>Tarayıcı yazdırma penceresinde ölçek “%100 / Gerçek boyut”, kenar boşluğu “Yok” ve üstbilgi/altbilgi kapalı olmalı. Test sayfasındaki cetvel çizgisini gerçek cetvelle ölçün.</li>
          <li>Yazıcı noktası 25,4 / dpi mm’dir (203 dpi = 0,1251 mm, 300 dpi = 0,0847 mm). Bar modülü bu noktanın tam katı seçilir ve sembol nokta ızgarasında başlar; en az 0,25 mm (203 dpi’da 2, 300 dpi’da 3 nokta).</li>
          <li>203 ve 300 dpi ortak bir ızgara paylaşmaz: yazıcınızın gerçek çözünürlüğünü seçin. Sürücü yeniden ölçeklerse nokta hizası bozulur.</li>
          <li>Kod 128 yalnız ASCII (harf, rakam, işaret) destekler. İç ürün kodları resmî GTIN değildir; EAN yalnız tedarikçi/şirket kaynaklı geçerli GTIN için kullanın.</li>
        </ul>
      </details>
    </section>
  );
}
