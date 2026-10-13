"use client";

import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Button } from "@29harf/ui";
import { accountGet, type CustomerAddress } from "@/lib/account-client";
import {
  checkoutGet,
  checkoutMutation,
  type CheckoutView,
  type BillingProfile,
} from "@/lib/checkout-client";

import {
  goToPayment,
  paymentConfig,
  prepareOrder,
  startPayment,
  type PaymentConfig,
} from "@/lib/payment-client";

import { BillingProfileFields } from "./billing-profile-fields";

function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value ?? 0);
}

function addressText(address: CustomerAddress) {
  return [
    address.addressLine1,
    address.addressLine2,
    `${address.district} / ${address.city}`,
    address.postalCode,
  ].filter(Boolean).join(" · ");
}

export function CheckoutFlow() {
  const [billingProfile, setBillingProfile] = useState<BillingProfile>({ type: "INDIVIDUAL", companyName: null, taxOffice: null, taxId: null });
  const [checkout, setCheckout] = useState<CheckoutView | null>(null);
  const [addresses, setAddresses] = useState<CustomerAddress[]>([]);
  const [shippingAddressId, setShippingAddressId] = useState<number | null>(null);
  const [billingAddressId, setBillingAddressId] = useState<number | null>(null);
  const [shippingMethod, setShippingMethod] = useState("STANDARD");
  const [couponCode, setCouponCode] = useState("");
  const [termsAccepted, setTermsAccepted] = useState(false);
  const [editingStep, setEditingStep] = useState<"ADDRESS" | "DELIVERY" | "PAYMENT" | null>(null);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [payment, setPayment] = useState<PaymentConfig>({ provider: "disabled", enabled: false, demo: false });
  const errorRef = useRef<HTMLParagraphElement>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [draft, addressList] = await Promise.all([
        checkoutGet(),
        accountGet<CustomerAddress[]>("addresses"),
      ]);
      setCheckout(draft);
      setBillingProfile(draft.billingProfile ?? { type: "INDIVIDUAL", companyName: null, taxOffice: null, taxId: null });
      setAddresses(addressList);
      setShippingAddressId(
        draft.shippingAddressId
          ?? addressList.find((address) => address.defaultShipping)?.id
          ?? addressList[0]?.id
          ?? null
      );
      setBillingAddressId(
        draft.billingAddressId
          ?? addressList.find((address) => address.defaultBilling)?.id
          ?? addressList[0]?.id
          ?? null
      );
      setShippingMethod(draft.shippingMethod ?? "STANDARD");
      setCouponCode(draft.couponCode ?? "");
      setTermsAccepted(draft.termsAccepted);
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = "/hesap/giris?next=/odeme";
        return;
      }
      setMessage(error instanceof Error ? error.message : "Checkout yüklenemedi.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    void paymentConfig().then(setPayment);
  }, [load]);

  async function beginPayment() {
    setBusy(true);
    setMessage("");
    try {
      const order = await prepareOrder();
      const started = await startPayment(order.orderKey);
      goToPayment(started.redirectUrl);
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = "/hesap/giris?next=/odeme";
        return;
      }
      setMessage(error instanceof Error ? error.message : "Ödeme başlatılamadı.");
      setBusy(false);
    }
  }

  useEffect(() => {
    if (message) errorRef.current?.focus();
  }, [message]);

  const activeStep = editingStep ?? checkout?.step ?? "ADDRESS";
  const quote = checkout?.quote ?? null;

  const selectedShippingAddress = useMemo(
    () => addresses.find((address) => address.id === shippingAddressId) ?? null,
    [addresses, shippingAddressId],
  );
  const selectedBillingAddress = useMemo(
    () => addresses.find((address) => address.id === billingAddressId) ?? null,
    [addresses, billingAddressId],
  );

  async function run(operation: () => Promise<CheckoutView>) {
    setBusy(true);
    setMessage("");
    try {
      const next = await operation();
      setCheckout(next);
      setEditingStep(null);
      setTermsAccepted(next.termsAccepted);
      return next;
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = "/hesap/giris?next=/odeme";
        return null;
      }
      setMessage(error instanceof Error ? error.message : "Checkout işlemi başarısız.");
      return null;
    } finally {
      setBusy(false);
    }
  }

  async function saveAddresses(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!shippingAddressId || !billingAddressId) {
      setMessage("Teslimat ve fatura adresi seçmelisin.");
      return;
    }
    await run(() => checkoutMutation("addresses", "PUT", {
      shippingAddressId,
      billingAddressId,
      billingProfile,
    }));
  }

  async function saveDelivery(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await run(() => checkoutMutation("delivery", "PUT", {
      shippingMethod,
      couponCode: couponCode.trim() || null,
    }));
  }

  async function acceptTerms() {
    if (!checkout?.termsVersion || !termsAccepted) {
      setMessage("Satış koşullarını onaylamalısın.");
      return;
    }
    await run(() => checkoutMutation("terms", "POST", {
      termsVersion: checkout.termsVersion,
      accepted: true,
    }));
  }

  if (loading) {
    return <section className="checkout-loading" aria-busy="true">Checkout hazırlanıyor…</section>;
  }

  if (!checkout) {
    return (
      <section className="checkout-empty">
        <span>Checkout kullanılamıyor</span>
        <h1>Sepet ve hesap bilgileri doğrulanamadı.</h1>
        {message && <p ref={errorRef} tabIndex={-1} role="alert">{message}</p>}
        <a className="h29-button h29-button--primary h29-button--md" href="/sepet">Sepete dön</a>
      </section>
    );
  }

  return (
    <div className="checkout-layout">
      <section className="checkout-main">
        <header className="checkout-heading">
          <span>Güvenli checkout</span>
          <h1>Siparişini tamamlamadan önce her adımı doğrula.</h1>
          <p>Fiyat, stok, adres ve koşul sürümü sunucuda yeniden kontrol edilir.</p>
        </header>

        {checkout.quoteChanged && (
          <div className="storefront__notice" role="status">
            <strong>Tutar güncellendi</strong>
            <span>Sepet değiştiği için koşul onayı sıfırlandı. Güncel özeti yeniden kontrol et.</span>
          </div>
        )}
        {checkout.message && (
          <div className="storefront__notice" role="status">
            <strong>Checkout</strong><span>{checkout.message}</span>
          </div>
        )}
        {message && (
          <p className="account-message" ref={errorRef} tabIndex={-1} role="alert">{message}</p>
        )}

        <ol className="checkout-steps" aria-label="Checkout adımları">
          {[
            ["ADDRESS", "1", "Adres"],
            ["DELIVERY", "2", "Teslimat"],
            ["PAYMENT", "3", "Ödeme"],
          ].map(([code, number, label]) => (
            <li key={code} data-active={activeStep === code} data-complete={
              code === "ADDRESS"
                ? checkout.step !== "ADDRESS"
                : code === "DELIVERY"
                  ? checkout.step === "PAYMENT"
                  : checkout.termsAccepted
            }>
              <span>{number}</span><strong>{label}</strong>
            </li>
          ))}
        </ol>

        {activeStep === "ADDRESS" && (
          <form className="checkout-panel" onSubmit={saveAddresses}>
            <div className="checkout-panel__heading">
              <div><span>1. adım</span><h2>Teslimat ve fatura adresi</h2></div>
              <a href="/hesabim#adresler">Adres defterini düzenle</a>
            </div>

            {addresses.length === 0 ? (
              <div className="checkout-address-empty">
                <strong>Kayıtlı adres yok.</strong>
                <p>Checkout'a devam etmek için hesabına bir teslimat adresi eklemelisin.</p>
                <a className="h29-button h29-button--primary h29-button--md" href="/hesabim#adresler">Adres ekle</a>
              </div>
            ) : (
              <>
                <fieldset className="checkout-address-group">
                  <legend>Teslimat adresi</legend>
                  {addresses.map((address) => (
                    <label className="checkout-address-card" key={address.id}>
                      <input
                        type="radio"
                        name="shippingAddress"
                        checked={shippingAddressId === address.id}
                        onChange={() => setShippingAddressId(address.id)}
                      />
                      <span>
                        <strong>{address.label} · {address.recipientName}</strong>
                        <small>{addressText(address)}</small>
                        <small>{address.phone}</small>
                      </span>
                    </label>
                  ))}
                </fieldset>

                <fieldset className="checkout-address-group">
                  <legend>Fatura adresi</legend>
                  {addresses.map((address) => (
                    <label className="checkout-address-card" key={address.id}>
                      <input
                        type="radio"
                        name="billingAddress"
                        checked={billingAddressId === address.id}
                        onChange={() => setBillingAddressId(address.id)}
                      />
                      <span>
                        <strong>{address.label} · {address.recipientName}</strong>
                        <small>{addressText(address)}</small>
                      </span>
                    </label>
                  ))}
                </fieldset>

                <BillingProfileFields value={billingProfile} onChange={setBillingProfile} disabled={busy} />
                <Button type="submit" disabled={busy || !shippingAddressId || !billingAddressId}>
                  {busy ? "Doğrulanıyor…" : "Teslimata devam et"}
                </Button>
              </>
            )}
          </form>
        )}

        {activeStep === "DELIVERY" && (
          <form className="checkout-panel" onSubmit={saveDelivery}>
            <div className="checkout-panel__heading">
              <div><span>2. adım</span><h2>Teslimat ve kupon</h2></div>
              <button type="button" onClick={() => setEditingStep("ADDRESS")}>Adresi değiştir</button>
            </div>

            <div className="checkout-address-summary">
              <div><small>Teslimat</small><strong>{selectedShippingAddress?.label ?? "Seçili adres"}</strong></div>
              <div><small>Fatura</small><strong>{selectedBillingAddress?.label ?? "Seçili adres"}</strong><small>{billingProfile.type === "BUSINESS" ? `Kurumsal · ${billingProfile.companyName}` : "Bireysel fatura"}</small></div>
            </div>

            <fieldset className="checkout-shipping-group">
              <legend>Teslimat yöntemi</legend>
              {checkout.shippingOptions.map((option) => (
                <label className="checkout-shipping-card" key={option.code}>
                  <input
                    type="radio"
                    name="shippingMethod"
                    value={option.code}
                    checked={shippingMethod === option.code}
                    onChange={() => setShippingMethod(option.code)}
                  />
                  <span>
                    <strong>{option.label}</strong>
                    <small>
                      {option.feeGross === null
                        ? "Ücret checkout özetinde hesaplanacak"
                        : option.feeGross === 0
                          ? "Ücretsiz"
                          : money(option.feeGross)}
                    </small>
                    <small>{option.estimatedDeliveryText ?? "Teslim tarihi henüz sağlayıcıdan alınmıyor."}</small>
                  </span>
                </label>
              ))}
            </fieldset>

            <label className="checkout-coupon">
              <span>Kupon kodu</span>
              <input
                value={couponCode}
                onChange={(event) => setCouponCode(event.target.value)}
                placeholder="Varsa kupon kodunu gir"
                autoComplete="off"
              />
            </label>

            <Button type="submit" disabled={busy || !shippingMethod}>
              {busy ? "Hesaplanıyor…" : "Ödeme adımına geç"}
            </Button>
          </form>
        )}

        {activeStep === "PAYMENT" && (
          <section className="checkout-panel">
            <div className="checkout-panel__heading">
              <div><span>3. adım</span><h2>Ödeme öncesi son kontrol</h2></div>
              <button type="button" onClick={() => setEditingStep("DELIVERY")}>Teslimatı değiştir</button>
            </div>

            {!checkout.termsConfigured ? (
              <div className="checkout-blocker" role="status">
                <strong>Satış koşulları henüz yapılandırılmadı.</strong>
                <p>Yetkili koşul sürümü tanımlanmadan gerçek ödeme başlatılmayacak.</p>
              </div>
            ) : (
              <label className="checkout-terms">
                <input
                  type="checkbox"
                  checked={termsAccepted}
                  onChange={(event) => setTermsAccepted(event.target.checked)}
                />
                <span>
                  <strong>Mesafeli satış ve ön bilgilendirme koşullarını okudum, kabul ediyorum.</strong>
                  <small>Koşul sürümü: {checkout.termsVersion}</small>
                </span>
              </label>
            )}

            {checkout.termsConfigured && !checkout.termsAccepted && (
              <Button type="button" disabled={busy || !termsAccepted} onClick={() => void acceptTerms()}>
                {busy ? "Doğrulanıyor…" : "Koşulları sunucuda onayla"}
              </Button>
            )}

            {checkout.termsAccepted && (
              <div className="checkout-success" role="status">
                <strong>Checkout doğrulaması tamamlandı.</strong>
                <span>Bu test ortamında gerçek ödeme alınmaz.</span>
              </div>
            )}

            {payment.enabled && payment.demo ? (
              <>
                <div className="checkout-blocker" role="note">
                  <strong>Demo ödeme — gerçek para çekilmez</strong>
                  <p>Bu ortamda ödeme demo sağlayıcıyla simüle edilir. Kart bilgisi istenmez.</p>
                </div>
                <Button
                  size="lg"
                  disabled={busy || !checkout.termsAccepted || !checkout.readyForPayment}
                  onClick={() => void beginPayment()}
                >
                  {busy ? "Yönlendiriliyor…" : "Demo ödemeye geç"}
                </Button>
              </>
            ) : payment.enabled ? (
              <Button
                size="lg"
                disabled={busy || !checkout.termsAccepted || !checkout.readyForPayment}
                onClick={() => void beginPayment()}
              >
                {busy ? "Yönlendiriliyor…" : "Güvenli ödemeye geç"}
              </Button>
            ) : (
              <Button size="lg" disabled>
                Gerçek ödeme henüz kapalı
              </Button>
            )}
          </section>
        )}
      </section>

      <aside className="checkout-summary" aria-label="Sipariş özeti">
        <span>Sipariş özeti</span>
        {quote ? (
          <>
            <div><small>Ürünler</small><strong>{money(quote.merchandiseGross)}</strong></div>
            {quote.discount > 0 && <div><small>İndirim</small><strong>−{money(quote.discount)}</strong></div>}
            <div><small>Kargo</small><strong>{quote.shippingGross === 0 ? "Ücretsiz" : money(quote.shippingGross)}</strong></div>
            <div><small>KDV</small><strong>{money(quote.vatTotal)}</strong></div>
            <div className="checkout-summary__total"><small>Genel toplam</small><strong>{money(quote.grandTotal)}</strong></div>
          </>
        ) : (
          <div className="checkout-summary__total"><small>Toplam</small><strong>Doğrulanamadı</strong></div>
        )}
        {checkout.previousQuotedGrandTotal !== null && checkout.quoteChanged && (
          <p>Önceki toplam: {money(checkout.previousQuotedGrandTotal)}</p>
        )}
        <p>Draft süresi: {new Date(checkout.expiresAt).toLocaleString("tr-TR")}</p>
        <a href="/sepet">Sepete dön</a>
      </aside>
    </div>
  );
}
