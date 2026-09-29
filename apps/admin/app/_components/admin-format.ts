export function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", {
    style: "currency",
    currency: "TRY",
  }).format(value ?? 0);
}

export function date(value: string | null | undefined) {
  if (!value) return "—";
  return new Date(value).toLocaleString("tr-TR");
}

export function quality(value: string) {
  if (value === "INSUFFICIENT") return "Yetersiz veri";
  if (value === "HIGH") return "Yüksek veri kalitesi";
  if (value === "MEDIUM") return "Orta veri kalitesi";
  return "Düşük veri kalitesi";
}

