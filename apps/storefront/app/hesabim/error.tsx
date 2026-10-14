"use client";

import { RouteError } from "@/app/components/route-state";

export default function AccountError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return <RouteError title="Hesabın şu anda görüntülenemiyor." reset={reset} />;
}
