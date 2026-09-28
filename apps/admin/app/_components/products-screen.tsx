"use client";

import { useState } from "react";
import { CatalogAdminPanel } from "../catalog-admin-panel";

export function ProductsScreen() {
  const [message, setMessage] = useState("");
  return <>
    <div className="admin-page-heading"><h1>Ürünler</h1><p>Ürünlerinizi, görsellerinizi ve katalog senkronizasyonunu yönetin.</p></div>
    {message && <div className="admin-alert" role="alert">{message}</div>}
    <CatalogAdminPanel onMessage={setMessage} />
  </>;
}
