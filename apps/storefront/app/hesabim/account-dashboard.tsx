"use client";

import { brand } from "@29harf/ui/brand";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Button } from "@29harf/ui";
import styles from "./account-dashboard.module.css";
import { filterFavorites } from "@/lib/favorite-search";
import { StockAlertsSection } from "./stock-alerts-section";
import { PriceAlertsSection } from "./price-alerts-section";
import { ProductQuestionsSection } from "./product-questions-section";
import { ProductReviewsSection } from "./product-reviews-section";
import { AccountSecurity } from "./account-security";
import {
  accountGet,
  accountMutation,
  type CustomerAddress,
  type FavoriteProduct,
  type OrderSummary,
  type PublicAccount,
} from "@/lib/account-client";

const emptyAddress = {
  label: "Ev",
  recipientName: "",
  phone: "",
  addressLine1: "",
  addressLine2: "",
  district: "",
  city: "İzmir",
  postalCode: "",
  defaultShipping: true,
  defaultBilling: true,
};

function localPhoneDigits(value: string) {
  let digits = value.replace(/\D/g, "");
  if (digits.startsWith("0090")) digits = digits.slice(4);
  else if (digits.startsWith("90") && digits.length >= 12) digits = digits.slice(2);
  if (digits.startsWith("0")) digits = digits.slice(1);
  return digits.slice(0, 10);
}

export function AccountDashboard() {
  const [account, setAccount] = useState<PublicAccount | null>(null);
  const [addresses, setAddresses] = useState<CustomerAddress[]>([]);
  const [favorites, setFavorites] = useState<FavoriteProduct[]>([]);
  const [favoriteQuery, setFavoriteQuery] = useState("");
  const [orders, setOrders] = useState<OrderSummary[]>([]);
  const [form, setForm] = useState(emptyAddress);
  const [message, setMessage] = useState("");
  const [editingId, setEditingId] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    try {
      const [me, addressList, favoriteList, orderList] = await Promise.all([
        accountGet<PublicAccount>("me"),
        accountGet<CustomerAddress[]>("addresses"),
        accountGet<FavoriteProduct[]>("favorites"),
        accountGet<OrderSummary[]>("orders"),
      ]);
      setAccount(me);
      setAddresses(addressList);
      setFavorites(favoriteList);
      setOrders(orderList);
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = "/hesap/giris";
        return;
      }
      setMessage("Hesap bilgileri yüklenemedi.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void refresh(); }, [refresh]);

  async function addAddress(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const phone = localPhoneDigits(form.phone);
    if (!/^5\d{9}$/.test(phone)) {
      setMessage("Telefon numarası +90 sonrası 10 hane olmalı ve 5 ile başlamalı.");
      return;
    }

    const payload = { ...form, phone: `+90${phone}` };
    try {
      if (editingId === null) {
        await accountMutation("addresses", "POST", payload);
        setMessage("Adres kaydedildi.");
      } else {
        await accountMutation(`addresses/${editingId}`, "PUT", payload);
        setMessage("Adres güncellendi.");
      }
      setEditingId(null);
      setForm(emptyAddress);
      await refresh();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Adres kaydedilemedi.");
    }
  }

  function editAddress(address: CustomerAddress) {
    setEditingId(address.id);
    setForm({
      label: address.label,
      recipientName: address.recipientName,
      phone: localPhoneDigits(address.phone),
      addressLine1: address.addressLine1,
      addressLine2: address.addressLine2 ?? "",
      district: address.district,
      city: address.city,
      postalCode: address.postalCode ?? "",
      defaultShipping: address.defaultShipping,
      defaultBilling: address.defaultBilling,
    });
    document.getElementById("address-form-title")?.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  async function deleteAddress(id: number) {
    await accountMutation(`addresses/${id}`, "DELETE");
    if (editingId === id) {
      setEditingId(null);
      setForm(emptyAddress);
    }
    await refresh();
  }

  async function removeFavorite(slug: string) {
    await accountMutation(`favorites/${encodeURIComponent(slug)}`, "DELETE");
    await refresh();
  }

  async function logout() {
    await accountMutation("logout", "POST");
    window.location.href = "/";
  }

  const visibleFavorites = filterFavorites(favorites, favoriteQuery);

  if (loading) {
    return <div className="account-loading" aria-busy="true">Hesap yükleniyor…</div>;
  }

  if (!account) return null;

  return (
    <div className="account-dashboard">
      <header className="account-dashboard__hero">
        <div>
          <span>Müşteri hesabı</span>
          <h1>Merhaba.</h1>
          <p>{account.email} · {account.emailVerified ? "e-posta doğrulandı" : "doğrulama bekliyor"}</p>
        </div>
        <Button variant="secondary" onClick={logout}>Çıkış yap</Button>
      </header>

      {message && <p className="account-message" role="status">{message}</p>}

      <nav className={styles.quickNav} aria-label="Hesabım bölümleri">
        <a href="#siparisler"><span>Siparişler</span><strong>{orders.length}</strong></a>
        <a href="#favoriler"><span>Favoriler</span><strong>{favorites.length}</strong></a>
        <a href="#adresler"><span>Adresler</span><strong>{addresses.length}</strong></a>
      </nav>

      <section className="account-section" id="adresler">
        <div className="account-section__heading">
          <div><span>Adres defteri</span><h2>Kayıtlı adresler</h2></div>
          <strong>{addresses.length}/20</strong>
        </div>
        <div className="address-grid">
          {addresses.map((address) => (
            <article className="address-card" key={address.id}>
              <div><strong>{address.label}</strong>{address.defaultShipping && <span>Varsayılan teslimat</span>}</div>
              <p>{address.recipientName}<br />{address.addressLine1}<br />{address.district} / {address.city}</p>
              <small>{address.phone}</small>
              <div className="address-card__actions">
                <button type="button" onClick={() => editAddress(address)}>Düzenle</button>
                <button type="button" onClick={() => deleteAddress(address.id)}>Adresi sil</button>
              </div>
            </article>
          ))}
          {addresses.length === 0 && <div className="account-empty">Henüz kayıtlı adres yok.</div>}
        </div>

        <form className="address-form" onSubmit={addAddress}>
          <h3 id="address-form-title">{editingId === null ? "Yeni adres ekle" : "Adresi düzenle"}</h3>
          <div className="address-form__grid">
            {[
              ["label", "Adres etiketi"],
              ["recipientName", "Ad soyad"],
              ["addressLine1", "Adres"],
              ["addressLine2", "Adres 2"],
              ["district", "İlçe"],
              ["city", "Şehir"],
              ["postalCode", "Posta kodu"],
            ].map(([key, label]) => (
              <label key={key}>
                <span>{label}</span>
                <input
                  value={String(form[key as keyof typeof form] ?? "")}
                  onChange={(event) => setForm((current) => ({ ...current, [key]: event.target.value }))}
                  required={!["postalCode", "addressLine2"].includes(key)}
                />
              </label>
            ))}
          </div>
          <label className={styles.phoneField}>
            <span>Telefon</span>
            <div className={styles.phoneControl}>
              <select aria-label="Ülke kodu" value="+90" onChange={() => undefined}>
                <option value="+90">Türkiye +90</option>
              </select>
              <input
                aria-label="Telefon numarası"
                type="tel"
                inputMode="numeric"
                autoComplete="tel-national"
                placeholder="5XXXXXXXXX"
                value={form.phone}
                pattern="5[0-9]{9}"
                required
                onChange={(event) => setForm((current) => ({
                  ...current,
                  phone: localPhoneDigits(event.target.value),
                }))}
              />
            </div>
            <small>+90 sonrası 10 hane; cep telefonu 5 ile başlamalı.</small>
          </label>
          <label className="account-check"><input type="checkbox" checked={form.defaultShipping} onChange={(event) => setForm((current) => ({ ...current, defaultShipping: event.target.checked }))} /> Varsayılan teslimat adresi</label>
          <label className="account-check"><input type="checkbox" checked={form.defaultBilling} onChange={(event) => setForm((current) => ({ ...current, defaultBilling: event.target.checked }))} /> Varsayılan fatura adresi</label>
          <Button type="submit">{editingId === null ? "Adresi kaydet" : "Değişiklikleri kaydet"}</Button>
          {editingId !== null && (
            <Button type="button" variant="secondary" onClick={() => { setEditingId(null); setForm(emptyAddress); }}>
              Düzenlemeyi iptal et
            </Button>
          )}
        </form>
      </section>


      <section className="account-section" id="siparisler">
        <div className="account-section__heading">
          <div><span>Siparişlerim</span><h2>Sipariş geçmişi ve kargo</h2></div>
          <strong>{orders.length}</strong>
        </div>
        <div className="order-history-list">
          {orders.map((order) => (
            <article className="order-history-card" key={order.orderKey}>
              <div>
                <span>{new Date(order.createdAt).toLocaleDateString("tr-TR")}</span>
                <strong>{order.orderKey}</strong>
                <small>{order.status} · {order.fulfilmentStatus}</small>
              </div>
              <div>
                <strong>{new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(order.grandTotal)}</strong>
                <a href={`/hesabim/siparis/${order.orderKey}`}>Siparişi ve kargoyu görüntüle →</a>
              </div>
            </article>
          ))}
          {orders.length === 0 && <div className="account-empty">Henüz sipariş yok.</div>}
        </div>
      </section>

      <section className="account-section" id="favoriler">
        <div className="account-section__heading"><div><span>Listelerim</span><h2>Favoriler</h2></div><strong>{favorites.length}</strong></div>
        {favorites.length > 0 && <div className={styles.favoriteSearch}>
          <label htmlFor="favorite-search">Favorilerde ara</label>
          <input id="favorite-search" type="search" value={favoriteQuery} onChange={(event) => setFavoriteQuery(event.target.value)} placeholder="Ürün veya marka ara" autoComplete="off" />
          <p role="status">{visibleFavorites.length} / {favorites.length} favori gösteriliyor</p>
        </div>}
        <div className="favorite-list">
          {visibleFavorites.map((favorite) => (
            <article key={favorite.slug}>
              <div>
                <span>{favorite.brand ?? brand.name}</span>
                <a href={`/urun/${favorite.slug}`}>{favorite.name}</a>
                <small>{new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(favorite.publicPrice)}</small>
              </div>
              <button type="button" onClick={() => removeFavorite(favorite.slug)}>Favoriden çıkar</button>
            </article>
          ))}
          {favorites.length === 0 && <div className="account-empty">Henüz favori ürün yok. Ürün detayından kalp ikonuyla ekleyebilirsin.</div>}
          {favorites.length > 0 && visibleFavorites.length === 0 && <div className="account-empty">Aramanla eşleşen favori bulunamadı.</div>}
        </div>
      </section>

      <StockAlertsSection />
      <PriceAlertsSection />

      <ProductReviewsSection />

      <ProductQuestionsSection />

      <AccountSecurity account={account} onAccountChange={setAccount} />

    </div>
  );
}
