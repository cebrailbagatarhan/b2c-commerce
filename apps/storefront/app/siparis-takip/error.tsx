"use client";

import { RouteError } from "@/app/components/route-state";

export default function OrderLookupError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Sipariş takibi şu anda kullanılamıyor." reset={reset} />;
}
