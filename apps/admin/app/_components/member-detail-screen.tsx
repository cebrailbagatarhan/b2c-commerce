"use client";

import Link from "next/link";
import { type MemberDetail } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, date } from "./admin-format";

export function MemberDetailScreen({ accountId }: { accountId: string }) {
  const { data: memberDetail, ...state } = useAdminData<MemberDetail>(`members/${accountId}`);
  if (!memberDetail) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section member-detail">
          <div className="admin-section-heading">
            <div><span>Üye detayı</span><h1>{memberDetail.member.email}</h1></div>
            <Link href="/uyeler" className="table-action">Üyelere dön</Link>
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
  );
}
