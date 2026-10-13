import type { StaffRole } from "../../lib/admin-client";

export const STAFF_ROLES: { value: StaffRole; label: string }[] = [
  { value: "ADMIN", label: "Yönetici (ADMIN)" },
  { value: "MANAGEMENT", label: "Yönetim" },
  { value: "SUPPORT", label: "Destek" },
  { value: "WAREHOUSE", label: "Depo" },
  { value: "CONTENT", label: "İçerik" },
];
export const roleLabel = (role: string) => STAFF_ROLES.find((r) => r.value === role)?.label ?? role;
export const statusLabel = (status: string) => (status === "ACTIVE" ? "Aktif" : "Devre dışı");
