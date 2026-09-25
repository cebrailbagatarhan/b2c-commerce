"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Button } from "@29harf/ui";
import {
  accountGet,
  accountMutation,
  type CustomerAddress,
  type FavoriteProduct,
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

export function AccountDashboard() {
  const [account, setAccount] = useState<PublicAccount | null>(null);
  const [addresses, setAddresses] = useState<CustomerAddress[]>([]);
  const [favorites, setFavorites] = useState<FavoriteProduct[]>([]);
  const [form, setForm] = useState(emptyAddress);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    try {
      const [me, addressList, favoriteList] = await Promise.all([
        accountGet<PublicAccount>("me"),
        accountGet<CustomerAddress[]>("addresses"),
        accountGet<FavoriteProduct[]>("favorites"),
      ]);
      setAccount(me);
      setAddresses(addressList);
      setFavorites(favoriteList);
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
    try {
      await accountMutation("addresses", "POST", form);
      setForm(emptyAddress);
      setMessage("Adres kaydedildi.");
      await refresh();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Adres kaydedilemedi.");
    }
  }

  async function deleteAddress(id: number) {
    await accountMutation(`addresses/${id}`, "DELETE");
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
              <button type="button" onClick={() => deleteAddress(address.id)}>Adresi sil</button>
            </article>
          ))}
          {addresses.length === 0 && <div className="account-empty">Henüz kayıtlı adres yok.</div>}
        </div>

        <form className="address-form" onSubmit={addAddress}>
          <h3>Yeni adres ekle</h3>
          <div className="address-form__grid">
            {[
              ["label", "Adres etiketi"],
              ["recipientName", "Ad soyad"],
              ["phone", "Telefon"],
              ["addressLine1", "Adres"],
              ["district", "İlçe"],
              ["city", "Şehir"],
              ["postalCode", "Posta kodu"],
            ].map(([key, label]) => (
              <label key={key}>
                <span>{label}</span>
                <input
                  value={String(form[key as keyof typeof form] ?? "")}
                  onChange={(event) => setForm((current) => ({ ...current, [key]: event.target.value }))}
                  required={!["postalCode"].includes(key)}
                />
              </label>
            ))}
          </div>
          <label className="account-check"><input type="checkbox" checked={form.defaultShipping} onChange={(event) => setForm((current) => ({ ...current, defaultShipping: event.target.checked }))} /> Varsayılan teslimat adresi</label>
          <label className="account-check"><input type="checkbox" checked={form.defaultBilling} onChange={(event) => setForm((current) => ({ ...current, defaultBilling: event.target.checked }))} /> Varsayılan fatura adresi</label>
          <Button type="submit">Adresi kaydet</Button>
        </form>
      </section>

      <section className="account-section" id="favoriler">
        <div className="account-section__heading"><div><span>Listelerim</span><h2>Favoriler</h2></div><strong>{favorites.length}</strong></div>
        <div className="favorite-list">
          {favorites.map((favorite) => (
            <article key={favorite.slug}>
              <div>
                <span>{favorite.brand ?? "29 Harf AVM"}</span>
                <a href={`/urun/${favorite.slug}`}>{favorite.name}</a>
                <small>{new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(favorite.publicPrice)}</small>
              </div>
              <button type="button" onClick={() => removeFavorite(favorite.slug)}>Favoriden çıkar</button>
            </article>
          ))}
          {favorites.length === 0 && <div className="account-empty">Henüz favori ürün yok. Ürün detayından kalp ikonuyla ekleyebilirsin.</div>}
        </div>
      </section>
    </div>
  );
}
