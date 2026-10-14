export type OrderExportStatus = "PENDING" | "IN_PROGRESS" | "EXPORTED" | "FAILED" | "DEAD";

export type OrderExportItem = {
  id: number;
  orderKey: string;
  orderStatus: string;
  grandTotal: number;
  currency: string;
  externalKey: string;
  status: OrderExportStatus;
  attempts: number;
  nextAttemptAt: string | null;
  outcomeUnknown: boolean;
  erpDocumentRef: string | null;
  exportMethod: "AUTOMATIC" | "MANUAL" | null;
  manualNote: string | null;
  lastError: string | null;
  lastAttemptAt: string | null;
  exportedAt: string | null;
  createdAt: string;
};

export type OrderExportPage = {
  items: OrderExportItem[];
  page: number;
  size: number;
  hasNext: boolean;
  counts: Record<string, number>;
  gatewayEnabled: boolean;
};

export type OrderExportDetail = {
  exists: boolean;
  job: OrderExportItem | null;
  gatewayEnabled: boolean;
  gatewayProvider: string;
};

export type OrderExportActionResult = { changed: boolean; status: string };

export const exportStatusLabels: Record<string, string> = {
  PENDING: "Sırada",
  IN_PROGRESS: "Aktarılıyor",
  FAILED: "Hata, yeniden denenecek",
  DEAD: "Takıldı (müdahale gerekli)",
  EXPORTED: "ERP'ye aktarıldı",
};

export const exportFlowNote =
  "ERP bağlantısı yapılandırılmadıysa ödenen siparişler kaybolmaz; bu ekranda sırada bekler ve bağlantı kurulunca aktarılır.";
