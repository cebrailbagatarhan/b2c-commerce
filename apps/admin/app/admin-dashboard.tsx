"use client";

import { BrandLogo } from "@29harf/ui";
import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import {
  adminGet,
  adminMutation,
  type DemandForecast,
  type Member,
  type MemberDetail,
  type NotificationRow,
  type OrderOps,
  type Overview,
  type SalesForecast,
  type Staff,
} from "../lib/admin-client";
import { CatalogAdminPanel } from "./catalog-admin-panel";
import { CampaignAdminPanel } from "./campaign-admin-panel";

function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value ?? 0);
}

function date(value: string | null | undefined) {
  if (!value) return "—";
  return new Date(value).toLocaleString("tr-TR");
}

function quality(value: string) {
  if (value === "INSUFFICIENT") return "Yetersiz veri";
  if (value === "HIGH") return "Yüksek veri kalitesi";
  if (value === "MEDIUM") return "Orta veri kalitesi";
  return "Düşük veri kalitesi";
}

export function AdminDashboard() {
  const [staff, setStaff] = useState<Staff | null>(null);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [overview, setOverview] = useState<Overview | null>(null);
  const [members, setMembers] = useState<Member[]>([]);
  const [orders, setOrders] = useState<OrderOps[]>([]);
  const [notifications, setNotifications] = useState<NotificationRow[]>([]);
  const [sales, setSales] = useState<SalesForecast | null>(null);
  const [demand, setDemand] = useState<DemandForecast[]>([]);
  const [memberDetail, setMemberDetail] = useState<MemberDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  const roles = useMemo(() => new Set(staff?.roles ?? []), [staff]);
  const canSupport = roles.has("ADMIN") || roles.has("MANAGEMENT") || roles.has("SUPPORT");
  const canSales = roles.has("ADMIN") || roles.has("MANAGEMENT");
  const canDemand = roles.has("ADMIN") || roles.has("MANAGEMENT") || roles.has("WAREHOUSE");
  const canContent = roles.has("ADMIN") || roles.has("MANAGEMENT") || roles.has("CONTENT");

  const loadData = useCallback(async (current: Staff) => {
    const currentRoles = new Set(current.roles);
    const support = currentRoles.has("ADMIN") || currentRoles.has("MANAGEMENT") || currentRoles.has("SUPPORT");
    const salesRole = currentRoles.has("ADMIN") || currentRoles.has("MANAGEMENT");
    const demandRole = currentRoles.has("ADMIN") || currentRoles.has("MANAGEMENT") || currentRoles.has("WAREHOUSE");

    const tasks: Promise<void>[] = [];
    if (support) {
      tasks.push(
        adminGet<Overview>("overview").then(setOverview),
        adminGet<Member[]>("members?limit=200").then(setMembers),
        adminGet<OrderOps[]>("orders?limit=200").then(setOrders),
        adminGet<NotificationRow[]>("notifications?limit=100").then(setNotifications),
      );
    }
    if (salesRole) {
      tasks.push(adminGet<SalesForecast>("analytics/sales-forecast").then(setSales));
    }
    if (demandRole) {
      tasks.push(adminGet<DemandForecast[]>("analytics/demand-forecast?limit=200").then(setDemand));
    }
    await Promise.all(tasks);
  }, []);

  useEffect(() => {
    let active = true;
    void adminGet<Staff>("auth/me")
      .then(async (current) => {
        if (!active) return;
        setStaff(current);
        await loadData(current);
      })
      .catch((error: Error & { status?: number }) => {
        if (!active || error.status === 401) return;
        setMessage(error.message);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [loadData]);

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setMessage("");
    try {
      const current = await adminMutation<Staff>("auth/login", { email, password });
      setStaff(current);
      setPassword("");
      await loadData(current);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Personel girişi başarısız.");
    } finally {
      setBusy(false);
    }
  }

  async function logout() {
    setBusy(true);
    setMessage("");
    try {
      await adminMutation<void>("auth/logout");
      setStaff(null);
      setOverview(null);
      setMembers([]);
      setOrders([]);
      setNotifications([]);
      setSales(null);
      setDemand([]);
      setMemberDetail(null);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Çıkış yapılamadı. Lütfen tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  async function retryNotification(id: number) {
    setBusy(true);
    setMessage("");
    try {
      await adminMutation<NotificationRow>(`notifications/${id}/retry`);
      setNotifications(await adminGet<NotificationRow[]>("notifications?limit=100"));
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Bildirim yeniden kuyruğa alınamadı.");
    } finally {
      setBusy(false);
    }
  }

  async function inspectMember(accountId: number) {
    setBusy(true);
    setMessage("");
    try {
      setMemberDetail(await adminGet<MemberDetail>(`members/${accountId}`));
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Üye detayı yüklenemedi.");
    } finally {
      setBusy(false);
    }
  }

  if (loading) {
    return <main className="admin-shell admin-loading">Yönetim verileri yükleniyor…</main>;
  }

  if (!staff) {
    return (
      <main className="admin-shell admin-login-shell">
        <section className="admin-login-card">
          <BrandLogo />
          <p className="eyebrow">29 HARF AVM · PERSONEL</p>
          <h1>Operasyon merkezi</h1>
          <p>Üye, giriş, sipariş, bildirim ve tahmin verileri yalnız yetkili personel oturumuyla açılır.</p>
          {message && <div className="admin-alert" role="alert">{message}</div>}
          <form onSubmit={login}>
            <label>
              <span>Personel e-posta</span>
              <input type="email" autoComplete="username" value={email} onChange={(event) => setEmail(event.target.value)} required />
            </label>
            <label>
              <span>Parola</span>
              <input type="password" autoComplete="current-password" value={password} onChange={(event) => setPassword(event.target.value)} required />
            </label>
            <button type="submit" disabled={busy}>{busy ? "Giriş yapılıyor…" : "Personel girişi"}</button>
          </form>
          <small>Bu alan yetkili 29 Harf personeli içindir. Erişim için yöneticinizle görüşün.</small>
        </section>
      </main>
    );
  }

  return (
    <main className="admin-shell">
      <header className="admin-topbar">
        <div className="admin-identity">
          <BrandLogo compact />
          <div>
            <p className="eyebrow">29 HARF AVM · YÖNETİM</p>
            <strong>{staff.email}</strong>
            <small>{staff.roles.join(" · ")}</small>
          </div>
        </div>
        <button type="button" onClick={() => void logout()} disabled={busy}>Çıkış</button>
      </header>

      <nav className="admin-nav" aria-label="Yönetim bölümleri">
        {canContent && <a href="#catalog-management">Ürünler</a>}
        {canContent && <a href="#campaign-management">Kampanyalar</a>}
        {canSupport && <a href="#admin-overview">Özet</a>}
        {canSales && <a href="#admin-sales">Satış tahmini</a>}
        {canDemand && <a href="#admin-demand">Stok / talep</a>}
        {canSupport && <a href="#admin-members">Üyeler</a>}
        {canSupport && <a href="#admin-orders">Siparişler</a>}
        {canSupport && <a href="#admin-notifications">Bildirimler</a>}
      </nav>

      {message && <div className="admin-alert" role="alert">{message}</div>}

      {canContent && <CatalogAdminPanel onMessage={setMessage} />}
      {canContent && <CampaignAdminPanel onMessage={setMessage} />}

      {canSupport && overview && (
        <section className="admin-section" id="admin-overview">
          <div className="admin-section-heading">
            <div><span>Canlı operasyon</span><h1>Üye ve satış görünümü</h1></div>
            <small>Ham parola veya kart verisi gösterilmez.</small>
          </div>
          <div className="metric-grid">
            <article><span>Toplam üye</span><strong>{overview.membersTotal}</strong><small>{overview.membersVerified} doğrulanmış</small></article>
            <article><span>Aktif üye · 7 gün</span><strong>{overview.activeMembers7d}</strong><small>{overview.logins7d} başarılı giriş</small></article>
            <article><span>Ödenmiş sipariş · 7 gün</span><strong>{overview.paidOrders7d}</strong><small>{money(overview.revenue7d)}</small></article>
            <article><span>Ciro · 30 gün</span><strong>{money(overview.revenue30d)}</strong><small>{overview.paidOrders30d} ödenmiş sipariş</small></article>
          </div>
        </section>
      )}

      {canSales && sales && (
        <section className="admin-section" id="admin-sales">
          <div className="admin-section-heading">
            <div><span>Satış tahmini</span><h2>Ödenmiş siparişlerden ağırlıklı hareketli ortalama</h2></div>
            <strong className="data-quality">{quality(sales.dataQuality)}</strong>
          </div>
          <div className="forecast-grid">
            <article><span>Gerçek ciro · 7 gün</span><strong>{money(sales.actualRevenue7d)}</strong></article>
            <article><span>Tahmin · sonraki 7 gün</span><strong>{sales.forecastRevenue7d === null ? "—" : money(sales.forecastRevenue7d)}</strong></article>
            <article><span>Tahmin · sonraki 30 gün</span><strong>{sales.forecastRevenue30d === null ? "—" : money(sales.forecastRevenue30d)}</strong></article>
            <article><span>Tahmini sipariş · 7 gün</span><strong>{sales.forecastOrders7d ?? "—"}</strong></article>
          </div>
          <p className="admin-note">{sales.note} Yöntem: {sales.method}; örnek: {sales.sampleDays} gün / {sales.paidOrdersInSample} ödenmiş sipariş.</p>
        </section>
      )}

      {canDemand && (
        <section className="admin-section" id="admin-demand">
          <div className="admin-section-heading">
            <div><span>Ürün talep tahmini</span><h2>SKU bazında talep ve stok kapsama süresi</h2></div>
            <small>Yalnız PAID siparişler kullanılır.</small>
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>SKU / ürün</th><th>7g</th><th>30g</th><th>Stok</th><th>7g tahmin</th><th>Stok gün</th><th>Risk</th><th>Veri</th></tr></thead>
              <tbody>
                {demand.map((row) => (
                  <tr key={row.skuCode}>
                    <td><strong>{row.productName}</strong><small>{row.skuCode}</small></td>
                    <td>{row.units7d}</td>
                    <td>{row.units30d}</td>
                    <td>{row.stockQuantity}</td>
                    <td>{row.forecastUnits7d ?? "—"}</td>
                    <td>{row.stockCoverDays ?? "—"}</td>
                    <td><span className={`risk risk-${row.stockRisk.toLowerCase()}`}>{row.stockRisk}</span></td>
                    <td>{quality(row.dataQuality)}</td>
                  </tr>
                ))}
                {demand.length === 0 && <tr><td colSpan={8}>Talep tahmini için henüz ödenmiş sipariş verisi yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {canSupport && (
        <section className="admin-section" id="admin-members">
          <div className="admin-section-heading">
            <div><span>Üyelik veritabanı</span><h2>Üyeler ve giriş durumu</h2></div>
            <small>{members.length} kayıt gösteriliyor</small>
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Üye</th><th>Doğrulama</th><th>Son giriş</th><th>Hatalı giriş · 30g</th><th>Ödenmiş sipariş</th><th>Ciro</th><th></th></tr></thead>
              <tbody>
                {members.map((member) => (
                  <tr key={member.accountId}>
                    <td><strong>{member.email}</strong><small>#{member.accountId} · {member.status}</small></td>
                    <td>{member.emailVerifiedAt ? "Doğrulandı" : "Bekliyor"}</td>
                    <td>{date(member.lastLoginAt)}</td>
                    <td>{member.failedLogin30d}</td>
                    <td>{member.paidOrders}</td>
                    <td>{money(member.paidRevenue)}</td>
                    <td><button className="table-action" type="button" onClick={() => void inspectMember(member.accountId)}>Detay</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {memberDetail && (
        <section className="admin-section member-detail">
          <div className="admin-section-heading">
            <div><span>Üye detayı</span><h2>{memberDetail.member.email}</h2></div>
            <button className="table-action" type="button" onClick={() => setMemberDetail(null)}>Kapat</button>
          </div>
          <div className="detail-grid">
            <article>
              <h3>Giriş geçmişi</h3>
              <ul>
                {memberDetail.accessEvents.map((event, index) => (
                  <li key={`${event.createdAt}-${index}`}><strong>{event.eventType}</strong><span>{date(event.createdAt)}</span></li>
                ))}
                {memberDetail.accessEvents.length === 0 && <li>Giriş olayı yok.</li>}
              </ul>
            </article>
            <article>
              <h3>Siparişler</h3>
              <ul>
                {memberDetail.orders.map((order) => (
                  <li key={order.orderKey}><strong>{order.orderKey} · {order.status}</strong><span>{money(order.grandTotal)} · {date(order.createdAt)}</span></li>
                ))}
                {memberDetail.orders.length === 0 && <li>Sipariş yok.</li>}
              </ul>
            </article>
          </div>
        </section>
      )}

      {canSupport && (
        <section className="admin-section" id="admin-orders">
          <div className="admin-section-heading">
            <div><span>Sipariş operasyonu</span><h2>Son siparişler</h2></div>
            <small>{orders.length} kayıt</small>
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Sipariş</th><th>Üye</th><th>Durum</th><th>Fulfilment</th><th>Tutar</th><th>Tarih</th></tr></thead>
              <tbody>
                {orders.map((order) => (
                  <tr key={order.orderKey}>
                    <td><strong>{order.orderKey}</strong></td>
                    <td>{order.email}</td>
                    <td>{order.status}</td>
                    <td>{order.fulfilmentStatus}</td>
                    <td>{money(order.grandTotal)}</td>
                    <td>{date(order.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {canSupport && (
        <section className="admin-section" id="admin-notifications">
          <div className="admin-section-heading">
            <div><span>Bildirim kuyruğu</span><h2>E-posta teslimat durumu</h2></div>
            <small>Token/payload gösterilmez.</small>
          </div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Şablon</th><th>Alıcı</th><th>Durum</th><th>Deneme</th><th>Gönderim</th><th>Hata</th><th></th></tr></thead>
              <tbody>
                {notifications.map((row) => (
                  <tr key={row.id}>
                    <td>{row.templateKey}</td>
                    <td>{row.recipientEmail}</td>
                    <td>{row.status}</td>
                    <td>{row.attempts}</td>
                    <td>{date(row.sentAt)}</td>
                    <td>{row.lastError ?? "—"}</td>
                    <td>{(row.status === "DEAD" || row.status === "RETRY") && (
                      <button className="table-action" type="button" disabled={busy} onClick={() => void retryNotification(row.id)}>
                        Yeniden dene
                      </button>
                    )}</td>
                  </tr>
                ))}
                {notifications.length === 0 && <tr><td colSpan={7}>Bildirim kaydı yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </main>
  );
}
