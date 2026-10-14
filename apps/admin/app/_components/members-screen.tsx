"use client";

import Link from "next/link";
import { type Member } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, date } from "./admin-format";

export function MembersScreen() {
  const { data: members, ...state } = useAdminData<Member[]>("members?limit=200");
  if (!members) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-members">
          <div className="admin-section-heading">
            <div><span>Üyelik veritabanı</span><h1>Üyeler ve giriş durumu</h1></div>
            <small>{members.length} kayıt gösteriliyor</small>
          </div>
          <div className="table-wrap" tabIndex={0}>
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
                    <td><Link className="table-action" href={`/uyeler/${member.accountId}`} prefetch={false}>Detay</Link></td>
                  </tr>
                ))}
                {members.length === 0 && <tr><td colSpan={7}>Üye kaydı yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
  );
}
