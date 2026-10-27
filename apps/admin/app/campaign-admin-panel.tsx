"use client";

import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import {
  adminGet,
  adminMutation,
  adminRequest,
  type AdminCategory,
  type AdminProduct,
  type AdminProductPage,
  type Campaign,
} from "../lib/admin-client";

type Props = {
  onMessage: (message: string) => void;
};

type CampaignForm = {
  name: string;
  slug: string;
  status: "DRAFT" | "ACTIVE" | "PAUSED" | "ENDED";
  bannerText: string;
  targetScope: "ALL" | "CATEGORY" | "PRODUCT";
  targetKey: string;
  startsAt: string;
  endsAt: string;
  couponCode: string;
  discountType: "PERCENT" | "FIXED";
  discountValue: string;
  maxUses: string;
};

function localInputDate(value: Date) {
  const parts = new Intl.DateTimeFormat("sv-SE", { timeZone: "Europe/Istanbul", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).formatToParts(value);
  const part = (type: string) => parts.find(p => p.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")}T${part("hour")}:${part("minute")}`;
}

function collectionState(row: Campaign) {
  if (row.status !== "ACTIVE") return "Gizli";
  const now = Date.now(), start = new Date(row.startsAt).getTime(), end = new Date(row.endsAt).getTime();
  if (end <= now) return "Süresi bitti · gizli";
  if (row.couponCode && (!row.couponActive || (row.maxUses !== null && row.usedCount >= row.maxUses))) return "Kupon kullanılamıyor · gizli";
  return start <= now ? "Güncel fırsatlar" : start <= now + 7*86400000 ? "Yakında" : "Başlangıca 7 gün kala görünür";
}

function initialForm(): CampaignForm {
  const start = new Date();
  const end = new Date(start.getTime() + 7 * 24 * 60 * 60 * 1000);
  return {
    name: "",
    slug: "",
    status: "DRAFT",
    bannerText: "",
    targetScope: "ALL",
    targetKey: "",
    startsAt: localInputDate(start),
    endsAt: localInputDate(end),
    couponCode: "",
    discountType: "PERCENT",
    discountValue: "10",
    maxUses: "",
  };
}

function toInput(value: string) {
  return localInputDate(new Date(value));
}

export function CampaignAdminPanel({ onMessage }: Props) {
  const [campaigns, setCampaigns] = useState<Campaign[]>([]);
  const [categories, setCategories] = useState<AdminCategory[]>([]);
  const [products, setProducts] = useState<AdminProduct[]>([]);
  const [form, setForm] = useState<CampaignForm>(initialForm);
  const [editingId, setEditingId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [productQuery, setProductQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [statusFilter, setStatusFilter] = useState<"ALL" | Campaign["status"]>("ALL");

  const visibleCampaigns = useMemo(
    () => statusFilter === "ALL" ? campaigns : campaigns.filter((row) => row.status === statusFilter),
    [campaigns, statusFilter],
  );

  const load = useCallback(async () => {
    const [campaignRows, categoryRows, productRows] = await Promise.all([
      adminGet<Campaign[]>("campaigns"),
      adminGet<AdminCategory[]>("catalog/categories"),
      adminGet<AdminProduct[]>("catalog/products?limit=500"),
    ]);
    setCampaigns(campaignRows);
    setCategories(categoryRows);
    setProducts(productRows);
  }, []);

  useEffect(() => {
    void load().catch((error) => onMessage(error instanceof Error ? error.message : "Kampanyalar yüklenemedi."));
  }, [load, onMessage]);

  function reset() {
    setEditingId(null);
    setForm(initialForm());
  }

  function edit(row: Campaign) {
    setEditingId(row.id);
    setForm({
      name: row.name,
      slug: row.slug,
      status: row.status,
      bannerText: row.bannerText ?? "",
      targetScope: row.targetScope,
      targetKey: row.targetKey ?? "",
      startsAt: toInput(row.startsAt),
      endsAt: toInput(row.endsAt),
      couponCode: row.couponCode ?? "",
      discountType: row.discountType ?? "PERCENT",
      discountValue: row.discountValue === null ? "10" : String(row.discountValue),
      maxUses: row.maxUses === null ? "" : String(row.maxUses),
    });
    window.setTimeout(() => document.getElementById("campaign-editor")?.scrollIntoView({ behavior: "smooth" }), 0);
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    onMessage("");
    try {
      const payload = {
        name: form.name,
        slug: form.slug,
        status: form.status,
        bannerText: form.bannerText,
        targetScope: form.targetScope,
        targetKey: form.targetScope === "ALL" ? null : form.targetKey,
        startsAt: new Date(`${form.startsAt}:00+03:00`).toISOString(),
        endsAt: new Date(`${form.endsAt}:00+03:00`).toISOString(),
        couponCode: form.couponCode.trim() || null,
        discountType: form.couponCode.trim() ? form.discountType : null,
        discountValue: form.couponCode.trim() ? Number(form.discountValue) : null,
        maxUses: form.couponCode.trim() && form.maxUses ? Number(form.maxUses) : null,
      };

      if (editingId === null) {
        await adminMutation<Campaign>("campaigns", payload);
        onMessage("Kampanya oluşturuldu.");
      } else {
        await adminRequest<Campaign>(`campaigns/${editingId}`, "PUT", payload);
        onMessage("Kampanya güncellendi.");
      }
      await load();
      reset();
    } catch (error) {
      onMessage(error instanceof Error ? error.message : "Kampanya kaydedilemedi.");
    } finally {
      setBusy(false);
    }
  }

  async function searchProducts() {
    setSearching(true);
    try {
      const result = await adminGet<AdminProductPage>(`catalog/products/search?q=${encodeURIComponent(productQuery)}&size=25`);
      setProducts(result.items);
      onMessage(`${result.total} eşleşme; ilk 25 ürün gösteriliyor. Gerekirse aramayı daraltın.`);
    } catch (error) { onMessage(error instanceof Error ? error.message : "Ürün araması yapılamadı."); }
    finally { setSearching(false); }
  }

  return (
    <section className="admin-section" id="campaign-management">
      <div className="admin-section-heading">
        <div><span>Pazarlama</span><h2>Kampanya ve kupon yönetimi</h2></div>
        <button className="table-action" type="button" onClick={reset}>Yeni kampanya</button>
      </div>

      <div className="admin-split admin-split--campaign">
        <form id="campaign-editor" className="admin-form" onSubmit={save}>
          <div className="admin-form__heading">
            <strong>{editingId === null ? "Yeni kampanya" : `Kampanya #${editingId}`}</strong>
            <small>Kupon alanlarını boş bırakırsan kampanya yalnız içerik/banner planı olur.</small>
          </div>
          <div className="form-grid">
            <label><span>Kampanya adı</span><input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
            <label><span>Slug</span><input value={form.slug} onChange={(e) => setForm({ ...form, slug: e.target.value.toLowerCase() })} required placeholder="hafta-sonu" /></label>
            <label>
              <span>Durum</span>
              <select value={form.status} onChange={(e) => setForm({ ...form, status: e.target.value as CampaignForm["status"] })}>
                <option value="DRAFT">Taslak</option>
                <option value="ACTIVE">Aktif</option>
                <option value="PAUSED">Duraklatıldı</option>
                <option value="ENDED">Bitti</option>
              </select>
            </label>
            <label>
              <span>Hedef</span>
              <select value={form.targetScope} onChange={(e) => setForm({ ...form, targetScope: e.target.value as CampaignForm["targetScope"] })}>
                <option value="ALL">Tüm mağaza</option>
                <option value="CATEGORY">Kategori</option>
                <option value="PRODUCT">Ürün</option>
              </select>
            </label>
            {form.targetScope === "CATEGORY" && (
              <label className="form-grid__wide">
                <span>Hedef kategori</span>
                <select value={form.targetKey} onChange={(e) => setForm({ ...form, targetKey: e.target.value })} required>
                  <option value="">Kategori seç</option>
                  {categories.map((category) => (
                    <option key={category.id} value={category.slug}>{category.name}</option>
                  ))}
                </select>
              </label>
            )}
            {form.targetScope === "PRODUCT" && (
              <label className="form-grid__wide">
                <span>Hedef ürün</span>
                <select value={form.targetKey} onChange={(e) => setForm({ ...form, targetKey: e.target.value })} required>
                  <option value="">Ürün seç</option>
                  {form.targetKey && !products.some(p => p.slug === form.targetKey) && <option value={form.targetKey}>{form.targetKey} · mevcut seçim</option>}
                  {products.map((product) => (
                    <option key={product.id} value={product.slug}>{product.name} · {product.skuCode ?? product.slug}</option>
                  ))}
                </select>
              </label>
            )}
            {form.targetScope === "PRODUCT" && <div className="form-grid__wide">
              <label><span>Koleksiyon ürünü ara</span><input value={productQuery} maxLength={200} onChange={e => setProductQuery(e.target.value)} placeholder="Ürün adı, SKU veya barkod" /></label>
              <button className="table-action" type="button" disabled={searching} onClick={() => void searchProducts()}>{searching ? "Aranıyor…" : "Ürünleri bul"}</button>
            </div>}
            <label className="form-grid__wide"><span>Banner metni</span><input value={form.bannerText} onChange={(e) => setForm({ ...form, bannerText: e.target.value })} placeholder="Hafta sonuna özel fırsatlar" /></label>
            <label><span>Başlangıç</span><input type="datetime-local" value={form.startsAt} onChange={(e) => setForm({ ...form, startsAt: e.target.value })} required /></label>
            <label><span>Bitiş</span><input type="datetime-local" value={form.endsAt} onChange={(e) => setForm({ ...form, endsAt: e.target.value })} required /></label>
          </div>

          <p className="admin-note">Başlangıç ve bitiş Türkiye saatiyle (Europe/Istanbul, UTC+3) girilir. Aktif kampanya mağazada koleksiyona dönüşür; başlamasına 7 gün kaldığında Yakında bölümünde, başlayınca Güncel fırsatlarda görünür. Bitiş anında gizlenir.</p>
          <div className="subform">
            <strong>İndirim kuponu</strong>
            <div className="form-grid">
              <label><span>Kupon kodu</span><input value={form.couponCode} onChange={(e) => setForm({ ...form, couponCode: e.target.value.toUpperCase() })} placeholder="HAFTA10" /></label>
              <label>
                <span>İndirim tipi</span>
                <select disabled={!form.couponCode.trim()} value={form.discountType} onChange={(e) => setForm({ ...form, discountType: e.target.value as CampaignForm["discountType"] })}>
                  <option value="PERCENT">Yüzde</option>
                  <option value="FIXED">Sabit TL</option>
                </select>
              </label>
              <label><span>İndirim değeri</span><input disabled={!form.couponCode.trim()} type="number" min="0.01" step="0.01" value={form.discountValue} onChange={(e) => setForm({ ...form, discountValue: e.target.value })} /></label>
              <label><span>Maks. kullanım</span><input disabled={!form.couponCode.trim()} type="number" min="1" step="1" value={form.maxUses} onChange={(e) => setForm({ ...form, maxUses: e.target.value })} placeholder="Sınırsız" /></label>
            </div>
          </div>

          <button className="primary-action" type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : editingId === null ? "Kampanyayı oluştur" : "Kampanyayı güncelle"}</button>
        </form>

        <div className="admin-form">
          <div className="admin-form__heading">
            <strong>Kampanya mantığı</strong>
            <small>Kupon motoruyla aynı geçerlilik aralığı kullanılır.</small>
          </div>
          <div className="campaign-guide">
            <article><strong>1</strong><span>Taslakta hazırlayıp tarih/indirim/mesajı kontrol et.</span></article>
            <article><strong>2</strong><span>ACTIVE olduğunda banner yalnız seçtiğin mağaza/kategori/ürün bağlamında gösterilir.</span></article>
            <article><strong>3</strong><span>Kategori veya ürün kuponu yalnız hedef ürünlerin tutarına indirim uygular; hedef dışı sepette reddedilir.</span></article>
            <article><strong>4</strong><span>Kullanım limiti ve kullanım sayısı gerçek kupon redemption kaydından gelir.</span></article>
          </div>
        </div>
      </div>

      <div className="admin-list-tools">
        <label>
          <span>Durum filtresi</span>
          <select value={statusFilter} onChange={(event) => setStatusFilter(event.target.value as "ALL" | Campaign["status"])}>
            <option value="ALL">Tüm kampanyalar</option>
            <option value="ACTIVE">Aktif</option>
            <option value="DRAFT">Taslak</option>
            <option value="PAUSED">Duraklatıldı</option>
            <option value="ENDED">Bitti</option>
          </select>
        </label>
        <small>{visibleCampaigns.length} / {campaigns.length} kampanya</small>
      </div>

      <div className="table-wrap" tabIndex={0}>
        <table>
          <thead><tr><th>Kampanya</th><th>Durum</th><th>Koleksiyon yayını</th><th>Hedef</th><th>Tarih</th><th>Kupon</th><th>İndirim</th><th>Kullanım</th><th></th></tr></thead>
          <tbody>
            {visibleCampaigns.map((row) => (
              <tr key={row.id}>
                <td><strong>{row.name}</strong><small>{row.bannerText ?? row.slug}</small></td>
                <td>{row.status}</td><td><strong>{collectionState(row)}</strong><small>Mağaza yolu: /firsatlar/{row.slug}</small></td>
                <td>{row.targetScope}{row.targetKey ? ` · ${row.targetKey}` : ""}</td>
                <td><small>{new Date(row.startsAt).toLocaleString("tr-TR", { timeZone: "Europe/Istanbul" })} → {new Date(row.endsAt).toLocaleString("tr-TR", { timeZone: "Europe/Istanbul" })}</small></td>
                <td>{row.couponCode ?? "—"}</td>
                <td>{row.discountValue === null ? "—" : `${row.discountValue}${row.discountType === "PERCENT" ? "%" : " TL"}`}</td>
                <td>{row.couponCode ? `${row.usedCount} / ${row.maxUses ?? "∞"}` : "—"}</td>
                <td><button className="table-action" type="button" onClick={() => edit(row)}>Düzenle</button></td>
              </tr>
            ))}
            {visibleCampaigns.length === 0 && <tr><td colSpan={9}>Bu filtrede kampanya yok.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
