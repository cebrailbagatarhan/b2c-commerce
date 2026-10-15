import type { ReactNode } from "react";
import { ResponsiveTables } from "../_components/responsive-tables";
import { AdminShell } from "../_components/admin-shell";

export default function PanelLayout({ children }: { children: ReactNode }) {
  return <AdminShell>{children}<ResponsiveTables /></AdminShell>;
}
