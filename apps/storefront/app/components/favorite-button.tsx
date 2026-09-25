"use client";

import { useEffect, useState } from "react";
import { accountGet, accountMutation, type FavoriteProduct } from "@/lib/account-client";

export function FavoriteButton({ slug }: { slug: string }) {
  const [favorite, setFavorite] = useState(false);
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    accountGet<FavoriteProduct[]>("favorites")
      .then((items) => {
        setSignedIn(true);
        setFavorite(items.some((item) => item.slug === slug));
      })
      .catch((error: Error & { status?: number }) => {
        setSignedIn(error.status === 401 ? false : null);
      });
  }, [slug]);

  async function toggle() {
    if (signedIn === false) {
      window.location.href = "/hesap/giris";
      return;
    }
    setBusy(true);
    try {
      if (favorite) {
        await accountMutation(`favorites/${encodeURIComponent(slug)}`, "DELETE");
        setFavorite(false);
      } else {
        await accountMutation(`favorites/${encodeURIComponent(slug)}`, "PUT");
        setFavorite(true);
        setSignedIn(true);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <button className="product-buy__favorite" type="button" onClick={toggle} disabled={busy}>
      {favorite ? "♥ Favorilerde" : "♡ Favorilere ekle"}
    </button>
  );
}
