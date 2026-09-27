"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import {
  adminGet,
  adminMutation,
  adminRequest,
  adminUpload,
  type AdminCategory,
  type AdminMedia,
  type AdminProduct,
  type CatalogSyncStatus,
} from "../lib/admin-client";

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
  const [media, setMedia] = useState<AdminMedia[]>([]);
  const [busy, setBusy] = useState(false);
  const [mediaBusy, setMediaBusy] = useState<string | null>(null);
  const [productQuery, setProductQuery] = useState("");
  const [sourceFilter, setSourceFilter] = useState<"ALL" | "ERP" | "ADMIN">("ALL");

  const selectedProduct = useMemo(
    () => products.find((item) => item.id === editingId) ?? null,
    [products, editingId],
  );

  const visibleProducts = useMemo(() => {
    const query = productQuery.trim().toLocaleLowerCase("tr-TR");
    return products.filter((product) => {
      if (sourceFilter !== "ALL" && product.sourceKind !== sourceFilter) return false;
      if (!query) return true;
      return [
        product.name,
        product.slug,
        product.skuCode ?? "",
        product.brandName ?? "",
        product.categoryName ?? "",
      ].some((value) => value.toLocaleLowerCase("tr-TR").includes(query));
    });
  }, [products, productQuery, sourceFilter]);

  const load = useCallback(async () => {
    const [productRows, categoryRows, syncStatus] = await Promise.all([
      adminGet<AdminProduct[]>("catalog/products?limit=500"),
      adminGet<AdminCategory[]>("catalog/categories"),
      adminGet<CatalogSyncStatus>("catalog/sync"),
    ]);
    setProducts(productRows);
    setCategories(categoryRows);
    setSync(syncStatus);
    if (!form.categorySlug && categoryRows[0]) {
      setForm((current) => ({ ...current, categorySlug: categoryRows[0].slug }));
    }
  }, [form.categorySlug]);

  useEffect(() => {
    void load().catch((error) => onMessage(error instanceof Error ? error.message : "Katalog yüklenemedi."));
  }, [load, onMessage]);

  useEffect(() => {
    if (editingId === null) {
      setMedia([]);
      return;
    }
    void adminGet<AdminMedia[]>(`catalog/products/${editingId}/media`)
      .then(setMedia)
      .catch((error) => onMessage(error instanceof Error ? error.message : "Medya yüklenemedi."));
  }, [editingId, onMessage]);

  function startNew() {
    setEditingId(null);
    setEditingSource(null);
    setMedia([]);
    setForm({
      ...emptyProduct,
      categorySlug: categories[0]?.slug ?? "",
    });
  }

  function edit(product: AdminProduct) {
    setEditingId(product.id);
    setEditingSource(product.sourceKind);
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
        await adminRequest<AdminProduct>(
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
              }
            : common,
        );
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
          altText: form.name || selectedProduct?.name || "Ürün medyası",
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
          </div>
          <button className="table-action" type="button" onClick={startNew}>Yeni ürün</button>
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
              <label><span>SKU</span><input disabled={editingSource === "ERP"} value={form.skuCode} onChange={(e) => setForm({ ...form, skuCode: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>Barkod</span><input disabled={editingSource === "ERP"} value={form.barcode} onChange={(e) => setForm({ ...form, barcode: e.target.value })} /></label>
              <label><span>Satış fiyatı</span><input disabled={editingSource === "ERP"} type="number" min="0" step="0.01" value={form.publicPrice} onChange={(e) => setForm({ ...form, publicPrice: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>Stok</span><input disabled={editingSource === "ERP"} type="number" min="0" step="0.001" value={form.stockQuantity} onChange={(e) => setForm({ ...form, stockQuantity: e.target.value })} required={editingSource !== "ERP"} /></label>
              <label><span>KDV %</span><input disabled={editingSource === "ERP"} type="number" min="0" max="100" step="0.01" value={form.vatRate} onChange={(e) => setForm({ ...form, vatRate: e.target.value })} required={editingSource !== "ERP"} /></label>
            </div>
            {editingSource === "ERP" && (
              <p className="admin-note">Netsis kaynaklı üründe ad/açıklama/marka/kategori/yayın kararı admin panelinden yönetilir; SKU, fiyat ve stok Netsis senkronizasyonundan gelir.</p>
            )}
            <button className="primary-action" type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : editingId === null ? "Ürünü oluştur" : "Değişiklikleri kaydet"}</button>
          </form>

          <div className="admin-form">
            <div className="admin-form__heading">
              <strong>Medya · 3 görsel + 1 video</strong>
              <small>{editingId === null ? "Önce ürünü oluştur" : selectedProduct?.name}</small>
            </div>
            <div className="media-grid">
              <MediaSlot kind="IMAGE" sortOrder={0} title="Ana görsel" />
              <MediaSlot kind="IMAGE" sortOrder={1} title="Görsel 2" />
              <MediaSlot kind="IMAGE" sortOrder={2} title="Görsel 3" />
              <MediaSlot kind="VIDEO" sortOrder={0} title="Kısa ürün videosu" />
            </div>
          </div>
        </div>

        <div className="admin-list-tools">
          <label>
            <span>Ürün ara</span>
            <input
              type="search"
              value={productQuery}
              onChange={(event) => setProductQuery(event.target.value)}
              placeholder="Ad, SKU, marka veya kategori"
            />
          </label>
          <label>
            <span>Kaynak</span>
            <select value={sourceFilter} onChange={(event) => setSourceFilter(event.target.value as "ALL" | "ERP" | "ADMIN")}>
              <option value="ALL">Tümü</option>
              <option value="ERP">Netsis</option>
              <option value="ADMIN">Manuel</option>
            </select>
          </label>
          <small>{visibleProducts.length} / {products.length} ürün</small>
        </div>

        <div className="table-wrap">
          <table>
            <thead><tr><th>Ürün</th><th>Kaynak</th><th>Kategori</th><th>SKU</th><th>Fiyat</th><th>Stok</th><th>Yayın</th><th>Medya</th><th></th></tr></thead>
            <tbody>
              {visibleProducts.map((product) => (
                <tr key={product.id}>
                  <td><strong>{product.name}</strong><small>{product.slug}</small></td>
                  <td><span className="source-badge">{product.sourceKind === "ERP" ? "NETSIS" : "MANUEL"}</span></td>
                  <td>{product.categoryName ?? "—"}</td>
                  <td>{product.skuCode ?? "—"}</td>
                  <td>{money(product.publicPrice)}</td>
                  <td>{product.stockQuantity ?? "—"}</td>
                  <td>{product.publicationStatus}{!product.active ? " · PASİF" : ""}</td>
                  <td>{product.imageCount}/3 görsel · {product.videoCount}/1 video</td>
                  <td><button className="table-action" type="button" onClick={() => edit(product)}>Düzenle</button></td>
                </tr>
              ))}
              {visibleProducts.length === 0 && <tr><td colSpan={9}>Aramana uygun katalog ürünü yok.</td></tr>}
            </tbody>
          </table>
        </div>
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
        <div className="table-wrap">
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
