"use client";

import { RouteError } from "@/app/components/route-state";

export default function OrderDetailError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Sipariş şu anda görüntülenemiyor." reset={reset} />;
}
