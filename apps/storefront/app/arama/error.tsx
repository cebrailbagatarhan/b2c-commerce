"use client";

import { RouteError } from "@/app/components/route-state";

export default function SearchError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Arama sonuçları şu anda yüklenemiyor." reset={reset} />;
}
