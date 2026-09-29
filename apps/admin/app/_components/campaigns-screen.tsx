"use client";

import { useState } from "react";
import { CampaignAdminPanel } from "../campaign-admin-panel";

export function CampaignsScreen() {
  const [message, setMessage] = useState("");
  return <>
    <div className="admin-page-heading"><h1>Kampanyalar</h1><p>Kampanyaları ve kuponları tek yerden düzenleyin.</p></div>
    {message && <div className="admin-alert" role="alert">{message}</div>}
    <CampaignAdminPanel onMessage={setMessage} />
  </>;
}
