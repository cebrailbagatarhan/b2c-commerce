"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import Link from "next/link";
import {
  adminGet,
  adminMutation,
  adminRequest,
  adminUpload,
  type AdminCategory,
  type AdminProductPage,
  type AdminProductCode,
  type AdminMedia,
  type AdminProduct,
  type CatalogSyncStatus,
} from "../lib/admin-client";

import { ReportExportButtons } from "./_components/report-export-buttons";
import { ComplementaryLinksEditor } from "./_components/complementary-links-editor";
import { catalogRows, catalogQuality } from "../lib/catalog-export";
import { CatalogSavedFilters } from "./_components/catalog-saved-filters";
import { CatalogSkuExport } from "./_components/catalog-sku-export";
import { MissingRequiredAttributes, ProductSkuList } from "./_components/product-sku-list";
import type { CatalogFilters } from "../lib/catalog-ops";

type Props = {
  onMessage: (message: string) => void;
};

type ProductForm = {
  name: string;
  slug: string;
  description: string;
  brandName: string;
  categorySlug: string;
  skuCode: string;
  barcode: string;
  publicPrice: string;
  stockQuantity: string;
  vatRate: string;
  publicationStatus: "DRAFT" | "PUBLISHED" | "ARCHIVED";
  active: boolean;
};

const emptyProduct: ProductForm = {
  name: "",
  slug: "",
  description: "",
  brandName: "",
  categorySlug: "",
  skuCode: "",
  barcode: "",
  publicPrice: "0",
  stockQuantity: "0",
  vatRate: "20",
  publicationStatus: "DRAFT",
  active: true,
};

function bytes(value: number) {
  if (value < 1024 * 1024) return `${Math.max(1, Math.round(value / 1024))} KB`;
  return `${(value / 1024 / 1024).toFixed(1)} MB`;
}

function money(value: number | null) {
  if (value === null) return "—";
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value);
}

export function CatalogAdminPanel({ onMessage }: Props) {
  const [products, setProducts] = useState<AdminProduct[]>([]);
  const [categories, setCategories] = useState<AdminCategory[]>([]);
  const [sync, setSync] = useState<CatalogSyncStatus | null>(null);
  const [form, setForm] = useState<ProductForm>(emptyProduct);
  const [editingId, setEditingId] = useState<number | null>(null);
  const [editingSource, setEditingSource] = useState<"ERP" | "ADMIN" | null>(null);
  const [editingSkuVersion, setEditingSkuVersion] = useState<number | null>(null);
  const [media, setMedia] = useState<AdminMedia[]>([]);
  const [busy, setBusy] = useState(false);
  const [mediaBusy, setMediaBusy] = useState<string | null>(null);
  const [productQuery, setProductQuery] = useState("");
  const [filterDraft, setFilterDraft] = useState({ source: "ALL", publication: "ALL", category: "", quality: "ALL" });
  const [filters, setFilters] = useState({ q: "", ...filterDraft });
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState(0);
  const [revision, setRevision] = useState(0);
  const [listLoading, setListLoading] = useState(true);
  const [listError, setListError] = useState("");
  const [codes, setCodes] = useState<AdminProductCode[]>([]);
  const [codeCount, setCodeCount] = useState(0);
  const [codesLoading, setCodesLoading] = useState(false);
  const [codesError, setCodesError] = useState("");
  const [skuListOpen, setSkuListOpen] = useState(false);
  const filterParams = new URLSearchParams(filters).toString();
  const load = useCallback(async () => { setRevision(value => value + 1); }, []);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const quality = params.get("quality") ?? "ALL";
    const publicationParam = params.get("publication") ?? "ALL";
    const initial = {
      source: "ALL",
      publication: ["DRAFT", "PUBLISHED", "ARCHIVED"].includes(publicationParam) ? publicationParam : "ALL",
      category: "",
      quality: Object.hasOwn(catalogQuality, quality) ? quality : "ALL",
    };
    const q = params.get("q") ?? "";
    if (q || initial.quality !== "ALL" || initial.publication !== "ALL") { setProductQuery(q); setFilterDraft(initial); setFilters({ q, ...initial }); }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void Promise.all([
      adminGet<AdminCategory[]>("catalog/categories", controller.signal),
      adminGet<CatalogSyncStatus>("catalog/sync", controller.signal),
    ]).then(([categoryRows, syncStatus]) => {
      if (controller.signal.aborted) return;
      setCategories(categoryRows); setSync(syncStatus);
      setForm(current => current.categorySlug || !categoryRows[0] ? current : { ...current, categorySlug: categoryRows[0].slug });
    }).catch(error => { if (!controller.signal.aborted) onMessage(error instanceof Error ? error.message : "Katalog bilgileri yüklenemedi."); });
    return () => controller.abort();
  }, [onMessage]);

  useEffect(() => {
    const controller = new AbortController();
    setListLoading(true); setListError(""); setProducts([]);
    void adminGet<AdminProductPage>(`catalog/products/search?${filterParams}&page=${page}&size=25`, controller.signal)
      .then(result => { if (!controller.signal.aborted) { setProducts(result.items); setTotal(result.total); } })
      .catch(error => { if (!controller.signal.aborted) setListError(error instanceof Error ? error.message : "Ürünler yüklenemedi."); })
      .finally(() => { if (!controller.signal.aborted) setListLoading(false); });
    return () => controller.abort();
  }, [filterParams, page, revision]);

  useEffect(() => { setSkuListOpen(false); }, [editingId]);

  useEffect(() => {
    setMedia([]); setCodes([]); setCodesError("");
    if (editingId === null) { setCodesLoading(false); return; }
    const controller = new AbortController();
    setCodesLoading(true);
    void adminGet<AdminMedia[]>(`catalog/products/${editingId}/media`, controller.signal)
      .then(result => { if (!controller.signal.aborted) setMedia(result); })
      .catch(error => { if (!controller.signal.aborted) onMessage(error instanceof Error ? error.message : "Medya yüklenemedi."); });
    void adminGet<AdminProductCode[]>(`catalog/products/${editingId}/codes`, controller.signal)
      .then(result => { if (!controller.signal.aborted) setCodes(result); })
      .catch(error => { if (!controller.signal.aborted) setCodesError(error instanceof Error ? error.message : "Kodlar yüklenemedi."); })
      .finally(() => { if (!controller.signal.aborted) setCodesLoading(false); });
    return () => controller.abort();
  }, [editingId, revision, onMessage]);

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setPage(0); setFilters({ q: productQuery.trim(), ...filterDraft });
  }

  function applySavedFilter(saved: CatalogFilters) {
    setProductQuery(saved.q);
    setFilterDraft({ source: saved.source, publication: saved.publication, category: saved.category, quality: saved.quality });
    setFilters(saved);
    setPage(0);
  }

  function startNew() {
    setEditingId(null);
    setEditingSource(null);
    setEditingSkuVersion(null);
    setMedia([]);
    setForm({
      ...emptyProduct,
      categorySlug: categories[0]?.slug ?? "",
    });
  }

  function edit(product: AdminProduct) {
    setEditingId(product.id);
    setEditingSource(product.sourceKind);
    setCodeCount(product.skuCount);
    setEditingSkuVersion(product.primarySkuVersion ?? null);
    setForm({
      name: product.name,
      slug: product.slug,
      description: product.description ?? "",
      brandName: product.brandName ?? "",
      categorySlug: product.categorySlug ?? categories[0]?.slug ?? "",
      skuCode: product.skuCode ?? "",
      barcode: product.barcode ?? "",
      publicPrice: String(product.publicPrice ?? 0),
      stockQuantity: String(product.stockQuantity ?? 0),
      vatRate: String(product.vatRate ?? 20),
      publicationStatus: product.publicationStatus,
      active: product.active,
    });
    window.setTimeout(() => document.getElementById("admin-product-editor")?.scrollIntoView({ behavior: "smooth" }), 0);
  }

  async function saveProduct(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    onMessage("");
    try {
      if (editingId === null) {
        const created = await adminMutation<AdminProduct>("catalog/products", {
          name: form.name,
          slug: form.slug,
          description: form.description,
          brandName: form.brandName,
          categorySlug: form.categorySlug,
          skuCode: form.skuCode,
          barcode: form.barcode,
          publicPrice: Number(form.publicPrice),
          stockQuantity: Number(form.stockQuantity),
          vatRate: Number(form.vatRate),
          published: form.publicationStatus === "PUBLISHED",
        });
        setEditingId(created.id);
        setEditingSource(created.sourceKind);
        setCodeCount(created.skuCount);
        setEditingSkuVersion(created.primarySkuVersion ?? null);
        onMessage("Ürün oluşturuldu. Şimdi üç görsel ve bir kısa video yükleyebilirsin.");
      } else {
        const common = {
          name: form.name,
          slug: form.slug,
          description: form.description,
          brandName: form.brandName,
          categorySlug: form.categorySlug,
          publicationStatus: form.publicationStatus,
          active: form.active,
        };
        const saved = await adminRequest<AdminProduct>(
          `catalog/products/${editingId}`,
          "PATCH",
          editingSource === "ADMIN"
            ? {
                ...common,
                skuCode: form.skuCode,
                barcode: form.barcode,
                publicPrice: Number(form.publicPrice),
                stockQuantity: Number(form.stockQuantity),
                vatRate: Number(form.vatRate),
                // Optimistic version of the edited SKU: a concurrent variant edit makes this a 409.
                ...(editingSkuVersion === null ? {} : { skuVersion: editingSkuVersion }),
              }
            : common,
        );
        setEditingSkuVersion(saved.primarySkuVersion ?? null);
        onMessage(
          editingSource === "ERP"
            ? "Netsis ürününün B2C içerik/yayın alanları güncellendi; fiyat ve stok ERP yönetiminde kaldı."
            : "Ürün güncellendi.",
        );
      }
      await load();
      if (editingId !== null) {
        setMedia(await adminGet<AdminMedia[]>(`catalog/products/${editingId}/media`));
      }
    } catch (error) {
      onMessage(error instanceof Error ? error.message : "Ürün kaydedilemedi.");
    } finally {
      setBusy(false);
    }
  }

  async function uploadMedia(file: File, kind: "IMAGE" | "VIDEO", sortOrder: number) {
    if (editingId === null) {
      onMessage("Önce ürünü kaydet.");
      return;
    }
    const key = `${kind}-${sortOrder}`;
    setMediaBusy(key);
    onMessage("");
    try {
      await adminUpload<AdminMedia>(
        `catalog/products/${editingId}/media`,
        file,
        {
          kind,
          sortOrder,
          altText: form.name || "Ürün medyası",
        },
      );
      setMedia(await adminGet<AdminMedia[]>(`catalog/products/${editingId}/media`));
      await load();
      onMessage(kind === "IMAGE" ? "Görsel optimize edilip kaydedildi." : "Video optimize edilip kaydedildi.");
    } catch (error) {
      onMessage(error instanceof Error ? error.message : "Medya yüklenemedi.");
    } finally {
      setMediaBusy(null);
    }
  }

  async function deleteMedia(asset: AdminMedia) {
    setMediaBusy(`${asset.kind}-${asset.sortOrder}`);
    try {
      await adminRequest<void>(`catalog/media/${asset.id}`, "DELETE");
      if (editingId !== null) {
        setMedia(await adminGet<AdminMedia[]>(`catalog/products/${editingId}/media`));
      }
      await load();
      onMessage("Medya kaldırıldı.");
    } catch (error) {
      onMessage(error instanceof Error ? error.message : "Medya kaldırılamadı.");
    } finally {
      setMediaBusy(null);
    }
  }

  async function enqueueSync(mode: "DELTA" | "FULL") {
    setBusy(true);
    try {
      await adminMutation(`catalog/sync?mode=${mode}`);
      setSync(await adminGet<CatalogSyncStatus>("catalog/sync"));
      onMessage(`Netsis ${mode} senkronizasyonu kalıcı kuyruğa alındı.`);
    } catch (error) {
      onMessage(error instanceof Error ? error.message : "Senkronizasyon başlatılamadı.");
    } finally {
      setBusy(false);
    }
  }

  function MediaSlot({ kind, sortOrder, title }: { kind: "IMAGE" | "VIDEO"; sortOrder: number; title: string }) {
    const asset = media.find((item) => item.kind === kind && item.sortOrder === sortOrder);
    const key = `${kind}-${sortOrder}`;
    return (
      <article className="media-slot">
        <div className="media-slot__preview">
          {asset ? (
            kind === "VIDEO" ? (
              <video src={`/api/media/${asset.id}`} controls playsInline preload="metadata" />
            ) : (
              <img src={`/api/media/${asset.id}`} alt={asset.altText ?? title} />
            )
          ) : (
            <span>{kind === "VIDEO" ? "▶" : "＋"}</span>
          )}
        </div>
        <div>
          <strong>{title}</strong>
          <small>
            {asset
              ? `${asset.width}×${asset.height} · ${bytes(asset.byteSize)} · optimize`
              : kind === "VIDEO"
                ? "MP4 · en fazla 15 sn · yüklemede optimize edilir"
                : "JPG/PNG/WebP · yüklemede JPEG optimize edilir"}
          </small>
        </div>
        <label className="file-action">
          {mediaBusy === key ? "İşleniyor…" : asset ? "Değiştir" : "Dosya seç"}
          <input
            type="file"
            accept={kind === "VIDEO" ? "video/mp4" : "image/jpeg,image/png,image/webp"}
            disabled={editingId === null || mediaBusy !== null}
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.currentTarget.value = "";
              if (file) void uploadMedia(file, kind, sortOrder);
            }}
          />
        </label>
        {asset && (
          <button
            className="danger-action"
            type="button"
            disabled={mediaBusy !== null}
            onClick={() => void deleteMedia(asset)}
          >
            Kaldır
          </button>
        )}
      </article>
    );
  }

  return (
    <>
      <section className="admin-section" id="catalog-management">
        <div className="admin-section-heading">
          <div>
            <span>Katalog yönetimi</span>
            <h2>Ürün tanımlama ve yayın</h2>
            <Link className="table-action" href="/urunler/aktarim">Excel / CSV ile toplu aktar</Link>
          </div>
          <button className="table-action" type="button" disabled={busy || mediaBusy !== null} onClick={startNew}>Yeni ürün</button>
        </div>

        <div className="admin-split">
          <form id="admin-product-editor" className="admin-form" onSubmit={saveProduct}>
            <div className="admin-form__heading">
              <strong>{editingId === null ? "Yeni manuel ürün" : `Ürün #${editingId}`}</strong>
              {editingSource && <span className="source-badge">{editingSource === "ERP" ? "NETSIS" : "MANUEL"}</span>}
            </div>
            <div className="form-grid">
              <label><span>Ürün adı</span><input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
              <label><span>Slug</span><input value={form.slug} onChange={(e) => setForm({ ...form, slug: e.target.value.toLowerCase() })} required placeholder="urun-adi" /></label>
              <label><span>Marka</span><input value={form.brandName} onChange={(e) => setForm({ ...form, brandName: e.target.value })} required /></label>
              <label>
                <span>Kategori</span>
                <select value={form.categorySlug} onChange={(e) => setForm({ ...form, categorySlug: e.target.value })} required>
                  <option value="">Kategori seç</option>
                  {categories.map((category) => <option value={category.slug} key={category.id}>{category.name}</option>)}
                </select>
              </label>
              <label className="form-grid__wide"><span>Açıklama</span><textarea rows={4} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} /></label>
              <label>
                <span>Yayın durumu</span>
                <select value={form.publicationStatus} onChange={(e) => setForm({ ...form, publicationStatus: e.target.value as ProductForm["publicationStatus"] })}>
                  <option value="DRAFT">Taslak</option>
                  <option value="PUBLISHED">Yayında</option>
                  <option value="ARCHIVED">Arşiv</option>
                </select>
              </label>
              <label className="check-row"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} /> Aktif</label>
              <label><span>SKU</span><input maxLength={96} disabled={editingSource === "ERP"} value={form.skuCode} onChange={(e) => setForm({ ...form, skuCode: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>Barkod</span><input maxLength={96} autoComplete="off" disabled={editingSource === "ERP"} value={form.barcode} onChange={(e) => setForm({ ...form, barcode: e.target.value })} /></label>
              <label><span>Satış fiyatı</span><input disabled={editingSource === "ERP"} type="number" min="0" step="0.01" value={form.publicPrice} onChange={(e) => setForm({ ...form, publicPrice: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>Stok</span><input disabled={editingSource === "ERP"} type="number" min="0" step="0.001" value={form.stockQuantity} onChange={(e) => setForm({ ...form, stockQuantity: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>KDV %</span><input disabled={editingSource === "ERP"} type="number" min="0" max="100" step="0.01" value={form.vatRate} onChange={(e) => setForm({ ...form, vatRate: e.target.value })} required={editingSource !== "ERP"} /></label>
            </div>
            <p className="admin-note">SKU şirket içi ürün kodudur. Barkodu metin olarak girin; baştaki sıfırlar korunur. Resmî GTIN ataması yapılmaz. Çok SKU’lu ürünlerde bu form ilk SKU’yu düzenler.</p>
            {editingSource === "ERP" && (
              <p className="admin-note">Netsis kaynaklı üründe ad/açıklama/marka/kategori/yayın kararı admin panelinden yönetilir; SKU, barkod, fiyat ve stok Netsis senkronizasyonundan gelir.</p>
            )}
            <button className="primary-action" type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : editingId === null ? "Ürünü oluştur" : "Değişiklikleri kaydet"}</button>
          </form>

          <div className="admin-form">
            <div className="admin-form__heading">
              <strong>Medya · 3 görsel + 1 video</strong>
              <small>{editingId === null ? "Önce ürünü oluştur" : form.name}</small>
            </div>
            {editingId !== null && <details className="catalog-codes" key={editingId} onToggle={event => setSkuListOpen(event.currentTarget.open)}>
              <summary>Ürünün SKU ve barkodları ({codeCount})</summary>
              {skuListOpen && <ProductSkuList productId={editingId} />}
            </details>}
            {editingId !== null && <MissingRequiredAttributes productId={editingId} />}
            {editingId !== null && <p><Link className="table-action" href={`/urunler/${editingId}/varyantlar`}>Tüm varyantları yönet</Link>{codes.length > 0 && <> <Link className="table-action" href={`/etiketler?ids=${codes.map(code => code.id).join(",")}`}>Etiket yazdır</Link></>}</p>}
            {editingId !== null && <ComplementaryLinksEditor key={editingId} productId={editingId} />}
            <div className="media-grid">
              <MediaSlot kind="IMAGE" sortOrder={0} title="Ana görsel" />
              <MediaSlot kind="IMAGE" sortOrder={1} title="Görsel 2" />
              <MediaSlot kind="IMAGE" sortOrder={2} title="Görsel 3" />
              <MediaSlot kind="VIDEO" sortOrder={0} title="Kısa ürün videosu" />
            </div>
          </div>
        </div>

        <form className="admin-list-tools catalog-filters" onSubmit={applyFilters} aria-label="Katalog filtreleri">
          <label><span>Ürün ara</span><input type="search" maxLength={200} value={productQuery} onChange={event => setProductQuery(event.target.value)} placeholder="Ad, SKU, barkod, marka veya kategori" /></label>
          <label><span>Kaynak filtresi</span><select value={filterDraft.source} onChange={e => setFilterDraft({ ...filterDraft, source: e.target.value })}><option value="ALL">Tüm kaynaklar</option><option value="ERP">Netsis</option><option value="ADMIN">Manuel</option></select></label>
          <label><span>Yayın filtresi</span><select value={filterDraft.publication} onChange={e => setFilterDraft({ ...filterDraft, publication: e.target.value })}><option value="ALL">Tüm yayın durumları</option><option value="DRAFT">Taslak</option><option value="PUBLISHED">Yayında</option><option value="ARCHIVED">Arşiv</option></select></label>
          <label><span>Kategori filtresi</span><select value={filterDraft.category} onChange={e => setFilterDraft({ ...filterDraft, category: e.target.value })}><option value="">Tüm kategoriler</option>{categories.map(category => <option value={category.slug} key={category.id}>{category.name}</option>)}</select></label>
          <label><span>Ürün kontrolü</span><select value={filterDraft.quality} onChange={e => setFilterDraft({ ...filterDraft, quality: e.target.value })}><option value="ALL">Tüm ürünler</option>{Object.entries(catalogQuality).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
          <button type="submit" className="primary-action">Filtreleri uygula</button>
          <button type="button" className="table-action" onClick={() => { const cleared = { source: "ALL", publication: "ALL", category: "", quality: "ALL" }; setProductQuery(""); setFilterDraft(cleared); setFilters({ q: "", ...cleared }); setPage(0); }}>Temizle</button>
        </form>
        <CatalogSavedFilters current={filters} onApply={applySavedFilter} />
        <p className="admin-note">Arama tüm SKU ve barkodları kapsar. Tablo ilk SKU’nun fiyat/stok/kodunu gösterir; diğer kodları Düzenle → Ürünün SKU ve barkodları bölümünde görebilirsiniz. Kontroller uyarıdır; yayın durumunu otomatik değiştirmez.</p>
        <div className="catalog-export">
          <strong>Uygulanan filtreleri dışa aktar</strong>
          <p className="admin-note">Tüm eşleşmeler, en fazla 5000 ürün. Sınır aşılırsa filtreyi daraltın. Kodların baştaki sıfırlarını korumak için Excel kullanın; CSV’yi metin sütunlarıyla içe aktarın.</p>
          <ReportExportButtons name="katalog" formats={["csv", "xlsx"]} rows={async () => catalogRows((await adminGet<AdminProductPage>(`catalog/products/export?${filterParams}`)).items)} />
        </div>
        <CatalogSkuExport filters={filters} />
        <p className="admin-note"><Link className="table-action" href="/urunler/kodlar">Kod incelemesi (tüm SKU’lar, sayfalı)</Link></p>
        {listLoading && <p role="status">Ürünler yükleniyor…</p>}
        {listError && <div role="alert"><p>{listError}</p><button className="table-action" type="button" onClick={() => void load()}>Ürünleri tekrar yükle</button></div>}

        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Ürün</th><th>Kaynak</th><th>Kategori</th><th>SKU / barkod</th><th>Fiyat</th><th>Stok</th><th>Yayın</th><th>Ürün kontrolleri</th><th></th></tr></thead>
            <tbody>
              {products.map((product) => (
                <tr key={product.id}>
                  <td><strong>{product.name}</strong><small>{product.slug}</small></td>
                  <td><span className="source-badge">{product.sourceKind === "ERP" ? "NETSIS" : "MANUEL"}</span></td>
                  <td>{product.categoryName ?? "—"}</td>
                  <td><strong>{product.skuCode ?? "—"}</strong><small>{product.barcode ?? "Barkod yok"}</small><small>{product.skuCount} SKU</small></td>
                  <td>{money(product.publicPrice)}</td>
                  <td>{product.stockQuantity ?? "—"}</td>
                  <td>{product.publicationStatus}{!product.active ? " · PASİF" : ""}</td>
                  <td>{product.qualityIssues.length === 0 ? "Eksik bulunmadı" : product.qualityIssues.map(issue => <small key={issue}>{catalogQuality[issue] ?? issue}</small>)}</td>
                  <td><button className="table-action" type="button" disabled={busy || mediaBusy !== null} onClick={() => edit(product)}>Düzenle</button></td>
                </tr>
              ))}
              {!listLoading && !listError && products.length === 0 && <tr><td colSpan={9}>Aramana uygun katalog ürünü yok.</td></tr>}
            </tbody>
          </table>
        </div>
        <nav className="inline-actions catalog-pagination" aria-label="Ürün sayfaları">
          <button className="table-action" type="button" disabled={listLoading || page === 0} onClick={() => setPage(value => value - 1)}>Önceki sayfa</button>
          <span aria-live="polite">{listLoading ? "Yükleniyor…" : listError ? "Liste kullanılamıyor" : `${total} ürün · Sayfa ${page + 1} / ${Math.max(1, Math.ceil(total / 25))}`}</span>
          <button className="table-action" type="button" disabled={listLoading || !!listError || (page + 1) * 25 >= total} onClick={() => setPage(value => value + 1)}>Sonraki sayfa</button>
        </nav>
      </section>

      <section className="admin-section">
        <div className="admin-section-heading">
          <div><span>Netsis senkronizasyonu</span><h2>ERP → commerce katalog projection</h2></div>
          <strong className={sync?.configured ? "status-ok" : "status-warn"}>{sync?.configured ? "BAĞLANTI HAZIR" : "DIŞ BAĞIMLILIK"}</strong>
        </div>
        <p className="admin-note">{sync?.note ?? "Senkronizasyon durumu yükleniyor…"}</p>
        <div className="inline-actions">
          <button className="primary-action" type="button" disabled={busy || !sync?.configured} onClick={() => void enqueueSync("DELTA")}>Delta senkronize et</button>
          <button className="table-action" type="button" disabled={busy || !sync?.configured} onClick={() => void enqueueSync("FULL")}>Tam senkronize et</button>
        </div>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Başlangıç</th><th>Kaynak</th><th>Mod</th><th>Durum</th><th>Görülen</th><th>Yeni</th><th>Güncel</th><th>Hata</th></tr></thead>
            <tbody>
              {(sync?.recentRuns ?? []).map((run) => (
                <tr key={run.id}>
                  <td>{new Date(run.startedAt).toLocaleString("tr-TR")}</td>
                  <td>{run.source}</td>
                  <td>{run.mode}</td>
                  <td>{run.status}</td>
                  <td>{run.seenCount}</td>
                  <td>{run.createdCount}</td>
                  <td>{run.updatedCount}</td>
                  <td>{run.errorMessage ?? "—"}</td>
                </tr>
              ))}
              {(sync?.recentRuns.length ?? 0) === 0 && <tr><td colSpan={8}>Henüz gerçek Netsis senkronizasyon koşusu yok.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}
