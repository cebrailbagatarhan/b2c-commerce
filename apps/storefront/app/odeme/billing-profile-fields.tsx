"use client";

import type { BillingProfile } from "@/lib/checkout-client";

export function BillingProfileFields({ value, onChange, disabled }: {
  value: BillingProfile; onChange: (value: BillingProfile) => void; disabled: boolean;
}) {
  const business = value.type === "BUSINESS";
  return <fieldset className="checkout-billing-profile" disabled={disabled}>
    <legend>Fatura bilgileri</legend>
    <div className="checkout-billing-types">
      <label><input type="radio" name="invoiceType" checked={!business} onChange={() => onChange({ type: "INDIVIDUAL", companyName: null, taxOffice: null, taxId: null })} /> Bireysel</label>
      <label><input type="radio" name="invoiceType" checked={business} onChange={() => onChange({ type: "BUSINESS", companyName: "", taxOffice: "", taxId: "" })} /> Kurumsal</label>
    </div>
    {business && <>
      <label>Ticari unvan<input required maxLength={200} autoComplete="organization" value={value.companyName ?? ""} onChange={(e) => onChange({ ...value, companyName: e.target.value })} /></label>
      <label>Vergi dairesi<input required maxLength={120} value={value.taxOffice ?? ""} onChange={(e) => onChange({ ...value, taxOffice: e.target.value })} /></label>
    </>}
    <label>{business ? "Vergi / T.C. kimlik numarası" : "T.C. kimlik numarası (isteğe bağlı)"}
      <input required={business} inputMode="numeric" autoComplete="off" pattern={business ? "[0-9]{10,11}" : "[0-9]{11}"} maxLength={11} value={value.taxId ?? ""} onChange={(e) => onChange({ ...value, taxId: e.target.value })} />
    </label>
    <small>{business ? "Vergi numarası 10, T.C. kimlik numarası 11 rakamdır." : "Fatura alıcısının adı, seçtiğiniz fatura adresindeki alıcı adından alınır."} Bilgiler bu sipariş için saklanır.</small>
  </fieldset>;
}
