"use client";

import { useState, type FormEvent } from "react";
import "../promotions.css";
import { adminGet, adminMutation, adminRequest } from "../../lib/admin-client";
import {
  draftFrom, emptyDraft, istanbulDisplay, promotionStatus, ruleSummary, scopeLabels, statusLabels, toInput, typeLabels, withScope,
  type Promotion, type PromotionDetail, type PromotionDraft, type PromotionScope, type PromotionType, type PromotionVersion,
} from "../../lib/promotions";
import { AdminLoadState, useAdminData } from "./admin-data";
import { PromotionTargetPicker } from "./promotion-target-picker";
import { money } from "./admin-format";
import { useStaff } from "./admin-shell";

const types = Object.keys(typeLabels) as PromotionType[];

function History({ versions }: { versions: PromotionVersion[] }) {
  return (
    <section className="promotion-history" aria-label="Sürüm geçmişi">
      <strong>Sürüm geçmişi</strong>
      <ol>
        {versions.map((entry) => (
          <li key={entry.version}>
            Sürüm {entry.version} · {istanbulDisplay(entry.changedAt)} · {entry.changedByEmail ?? "Bilinmeyen personel"}
          </li>
        ))}
      </ol>
    </section>
  );
}

export function PromotionsScreen() {
  const staff = useStaff();
  const canEdit = staff.roles.some((role) => role === "ADMIN" || role === "MANAGEMENT");
  const { data, reload, ...state } = useAdminData<Promotion[]>("promotions");
  const [draft, setDraft] = useState<PromotionDraft>(() => emptyDraft());
  const [versions, setVersions] = useState<PromotionVersion[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  const set = <K extends keyof PromotionDraft>(key: K, value: PromotionDraft[K]) => setDraft((current) => ({ ...current, [key]: value }));

  function changeType(type: PromotionType) {
    // ALL is only valid for the cart-threshold type.
    setDraft((current) => withScope(
      { ...current, type },
      type === "THRESHOLD_FIXED" ? "ALL" : current.targetScope === "ALL" ? "CATEGORY" : current.targetScope,
    ));
  }

  async function open(promotion: Promotion) {
    setMessage("");
    setDraft(draftFrom(promotion));
    setVersions([]);
    try {
      const detail = await adminGet<PromotionDetail>(`promotions/${promotion.id}`);
      setVersions(detail.versions);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Sürüm geçmişi yüklenemedi.");
    }
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    if (busy || !canEdit) return;
    if (draft.targetScope !== "ALL" && draft.targets.length === 0) {
      setMessage("En az bir hedef seçin (kategori, marka veya ürün).");
      return;
    }
    setBusy(true);
    setMessage("");
    try {
      const body = toInput(draft);
      const detail = draft.id === null
        ? await adminMutation<PromotionDetail>("promotions", body)
        : await adminRequest<PromotionDetail>(`promotions/${draft.id}`, "PUT", body);
      setDraft(draftFrom(detail.promotion));
      setVersions(detail.versions);
      setMessage(`Kampanya kaydedildi (sürüm ${detail.promotion.version}).`);
      reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Kampanya kaydedilemedi.");
    } finally {
      setBusy(false);
    }
  }

  if (!data) return <AdminLoadState {...state} reload={reload} />;
  const scopes = (draft.type === "THRESHOLD_FIXED" ? ["ALL", "CATEGORY", "BRAND", "PRODUCT"] : ["CATEGORY", "BRAND", "PRODUCT"]) as PromotionScope[];
  return (
    <section className="admin-section" id="admin-promotions">
      <div className="admin-section-heading">
        <div><span>Pazarlama</span><h1>Otomatik kampanyalar</h1></div>
        <small>{data.length} kural</small>
      </div>
      <p className="admin-note">
        Hedefleri listeden arayıp seçin. Üst kategori seçilirse alt kategorilerdeki ürünler de kapsanır (kuponlar yalnız doğrudan kategori üyeliğine bakar).
        Kurallar sepette ve ödemede otomatik uygulanır; tutarları her zaman sunucu hesaplar. Değerlendirme sırası: öncelik (küçük önce), sonra kimlik.
        Bir ürün satırı en fazla bir kampanyadan yararlanır. Birleşemez işaretli bir kampanyanın uyguladığı satırlarda kupon geçmez.
        Tarihler Europe/Istanbul saatidir. Her düzenleme yeni bir sürüm olarak saklanır ve denetim kaydına yazılır.
      </p>
      {message && <div className="admin-alert" role="status">{message}</div>}
      {!canEdit && <p className="admin-note promotion-readonly">Bu bölümü yalnız görüntüleyebilirsiniz; kural değişikliği için yönetici yetkisi gerekir.</p>}

      {canEdit && (
        <form className="admin-form promotion-form" onSubmit={save} aria-label="Kampanya formu">
          <div className="admin-form__heading">
            <strong>{draft.id === null ? "Yeni kampanya" : `Kampanyayı düzenle · sürüm ${draft.version}`}</strong>
          </div>
          <div className="promotion-fields">
            <label>Müşteriye görünen ad<input type="text" value={draft.name} maxLength={120} required onChange={(e) => set("name", e.target.value)} /></label>
            <label>Kampanya tipi
              <select value={draft.type} onChange={(e) => changeType(e.target.value as PromotionType)}>
                {types.map((type) => <option key={type} value={type}>{typeLabels[type]}</option>)}
              </select>
            </label>
            <label>Hedef türü
              <select value={draft.targetScope} onChange={(e) => setDraft((current) => withScope(current, e.target.value as PromotionScope))}>
                {scopes.map((scope) => <option key={scope} value={scope}>{scopeLabels[scope]}</option>)}
              </select>
            </label>
          </div>
          {draft.targetScope !== "ALL" && (
            <PromotionTargetPicker kind={draft.targetScope} targets={draft.targets} onChange={(targets) => set("targets", targets)} />
          )}
          <div className="promotion-fields">
            {draft.type === "PERCENT_OFF" && (
              <label>İndirim yüzdesi<input type="text" inputMode="decimal" value={draft.percentOff} required onChange={(e) => set("percentOff", e.target.value)} /></label>
            )}
            {draft.type === "THRESHOLD_FIXED" && (
              <>
                <label>Sepet eşiği (KDV dahil, TL)<input type="text" inputMode="decimal" value={draft.thresholdGross} required onChange={(e) => set("thresholdGross", e.target.value)} /></label>
                <label>İndirim tutarı (TL)<input type="text" inputMode="decimal" value={draft.fixedOff} required onChange={(e) => set("fixedOff", e.target.value)} /></label>
              </>
            )}
            {draft.type === "BUY_X_PAY_Y" && (
              <>
                <label>Alınan adet (X)<input type="number" min={2} max={20} value={draft.buyQuantity} required onChange={(e) => set("buyQuantity", e.target.value)} /></label>
                <label>Ödenen adet (Y)<input type="number" min={1} max={19} value={draft.payQuantity} required onChange={(e) => set("payQuantity", e.target.value)} /></label>
              </>
            )}
            <label>Sipariş başına üst sınır (TL, boş = sınırsız)<input type="text" inputMode="decimal" value={draft.maxDiscount} onChange={(e) => set("maxDiscount", e.target.value)} /></label>
            <label>Öncelik (küçük önce)<input type="number" min={0} max={10000} value={draft.priority} required onChange={(e) => set("priority", e.target.value)} /></label>
          </div>
          <div className="promotion-fields">
            <label>Başlangıç (İstanbul saati)<input type="datetime-local" value={draft.startsAt} required onChange={(e) => set("startsAt", e.target.value)} /></label>
            <label>Bitiş (İstanbul saati)<input type="datetime-local" value={draft.endsAt} required onChange={(e) => set("endsAt", e.target.value)} /></label>
          </div>
          <div className="promotion-checks">
            <label><input type="checkbox" checked={draft.active} onChange={(e) => set("active", e.target.checked)} /> Etkin</label>
            <label><input type="checkbox" checked={draft.stackableWithCoupon} onChange={(e) => set("stackableWithCoupon", e.target.checked)} /> Kuponla birleşebilir</label>
          </div>
          <div className="promotion-actions">
            <button className="primary-action" type="submit" disabled={busy}>{draft.id === null ? "Kampanya ekle" : "Değişiklikleri kaydet"}</button>
            {draft.id !== null && (
              <button type="button" className="table-action" onClick={() => { setDraft(emptyDraft()); setVersions([]); setMessage(""); }}>Yeni kampanya başlat</button>
            )}
          </div>
          {draft.id !== null && versions.length > 0 && <History versions={versions} />}
        </form>
      )}

      <div className="table-wrap promotion-table" tabIndex={0}>
        <table>
          <thead><tr><th>Kampanya</th><th>Kural</th><th>Durum</th><th>Geçerlilik</th><th></th></tr></thead>
          <tbody>
            {data.map((promotion) => {
              const status = promotionStatus(promotion);
              return (
                <tr key={promotion.id}>
                  <td>
                    <span className="promotion-name">{promotion.name}</span>
                    <small>Öncelik {promotion.priority} · sürüm {promotion.version}</small>
                  </td>
                  <td>
                    {typeLabels[promotion.type]}
                    <small>{ruleSummary(promotion, money)}</small>
                    <small>{promotion.stackableWithCoupon ? "Kuponla birleşebilir" : "Kuponla birleşmez"}</small>
                  </td>
                  <td>{statusLabels[status]}</td>
                  <td>{istanbulDisplay(promotion.startsAt)} – {istanbulDisplay(promotion.endsAt)}</td>
                  <td>
                    {canEdit
                      ? <button type="button" className="table-action" aria-label={`${promotion.name} düzenle`} onClick={() => void open(promotion)}>Düzenle</button>
                      : null}
                  </td>
                </tr>
              );
            })}
            {data.length === 0 && <tr><td colSpan={5}>Henüz otomatik kampanya yok.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
