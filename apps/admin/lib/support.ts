export type TimelineItem = {
  type: string;
  group: string;
  time: string;
  summary: string;
  link: string | null;
};
export type TimelinePage = { items: TimelineItem[]; total: number; page: number; size: number };

export type SupportNote = {
  id: number;
  accountId: number;
  orderKey: string | null;
  authorName: string | null;
  body: string;
  createdAt: string;
  editedAt: string | null;
  editable: boolean;
};

export type CannedReply = {
  id: number;
  title: string;
  category: string;
  body: string;
  active: boolean;
  version: number;
  createdAt: string;
  updatedAt: string;
};
export type RenderedReply = { text: string; unresolved: string[] };
export type QueuedMessage = { notificationId: number; status: string; duplicate: boolean };

export const timelineGroups: Record<string, string> = {
  ACCOUNT: "Hesap",
  ORDER: "Sipariş",
  SHIPMENT: "Kargo",
  RETURN: "İade",
  NOTIFICATION: "Bildirim",
  STOCK_ALERT: "Stok haberi",
  SUPPORT_NOTE: "Destek notu",
  OTHER: "Diğer",
};

export const cannedPlaceholders = ["musteriAdi", "siparisNo", "siparisDurumu", "takipNo", "personelAdi"] as const;
