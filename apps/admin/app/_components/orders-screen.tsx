"use client";

import { type OrderOps } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, date } from "./admin-format";

export function OrdersScreen() {
  const { data: orders, ...state } = useAdminData<OrderOps[]>("orders?limit=200");
  if (!orders) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-orders">
          <div className="admin-section-heading">
            <div><span>Sipariş operasyonu</span><h1>Son siparişler</h1></div>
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
                {orders.length === 0 && <tr><td colSpan={6}>Sipariş kaydı yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
  );
}
