"use client";

import { useCallback, useEffect, useState } from "react";
import { adminGet } from "../../lib/admin-client";

export function useAdminData<T>(path: string) {
  const [data, setData] = useState<T | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);
  const reload = useCallback(() => setAttempt((value) => value + 1), []);
  useEffect(() => {
    const controller = new AbortController();
    setData(null);
    setError("");
    setLoading(true);
    void adminGet<T>(path, controller.signal)
      .then((result) => { if (!controller.signal.aborted) setData(result); })
      .catch((reason) => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : "Veriler yüklenemedi."); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [path, attempt]);
  return { data, loading, error, reload };
}

export function AdminLoadState({ loading, error, reload }: { loading: boolean; error: string; reload: () => void }) {
  return (
    <section className="admin-section admin-page-state" aria-busy={loading}>
      {loading ? <p role="status">Veriler yükleniyor…</p> : <><h1>Veriler yüklenemedi</h1><p role="alert">{error || "Lütfen tekrar deneyin."}</p><button type="button" className="primary-action" onClick={reload}>Tekrar dene</button></>}
    </section>
  );
}
