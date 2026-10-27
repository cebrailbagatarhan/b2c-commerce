"use client";

import { RouteError } from "@/app/components/route-state";

export default function ProductError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Ürün şu anda görüntülenemiyor." reset={reset} />;
}
