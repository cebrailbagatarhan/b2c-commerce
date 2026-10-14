"use client";

import { RouteError } from "@/app/components/route-state";

export default function CartError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Sepet şu anda görüntülenemiyor." text="Sepetindeki ürünler korunuyor. Birkaç saniye sonra tekrar deneyebilirsin." reset={reset} />;
}
