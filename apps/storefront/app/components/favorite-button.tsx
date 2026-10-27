"use client";

import { useEffect, useState } from "react";
import { HeartIcon } from "@29harf/ui";
import { accountGet, accountMutation, type FavoriteProduct } from "@/lib/account-client";

export function FavoriteButton({ slug, compact = false }: { slug: string; compact?: boolean }) {
  const [favorite, setFavorite] = useState(false);
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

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
    setError("");
    if (signedIn === false) {
      window.location.href = `/hesap/giris?next=${encodeURIComponent(`/urun/${slug}`)}`;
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
    } catch (requestError) {
      if ((requestError as Error & { status?: number }).status === 401) {
        window.location.href = `/hesap/giris?next=${encodeURIComponent(`/urun/${slug}`)}`;
        return;
      }
      setError("Favori güncellenemedi. Lütfen tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <button className={compact ? "h29-icon-button h29-product-card__favorite" : "product-buy__favorite"} type="button" onClick={() => void toggle()} disabled={busy} aria-pressed={favorite} aria-label={favorite ? "Favorilerden çıkar" : "Favorilere ekle"}>
        {compact ? <HeartIcon fill={favorite ? "currentColor" : "none"} /> : favorite ? "♥ Favorilerde" : "♡ Favorilere ekle"}
      </button>
      {error && <span className={compact ? "favorite-error favorite-error--compact" : "favorite-error"} role="alert">{error}</span>}
    </>
  );
}
