export const taskStatus: Record<string, string> = {
  BEKLIYOR: "Bekliyor",
  TOPLANIYOR: "Toplanıyor",
  TOPLANDI: "Toplandı",
  PAKETLENDI: "Paketlendi",
};

export type FulfilmentQueueRow = {
  orderKey: string;
  taskStatus: string;
  assigneeStaffId: number | null;
  assigneeEmail: string | null;
  version: number;
  paidAt: string | null;
  lineCount: number;
  unitCount: number;
  pickedUnits: number;
};
export type FulfilmentQueue = { items: FulfilmentQueueRow[]; total: number; page: number; size: number };

export type FulfilmentLine = {
  lineNo: number;
  skuCode: string;
  productName: string;
  barcode: string | null;
  quantity: number;
  picked: number;
};
export type FulfilmentScanRow = {
  id: number;
  lineNo: number;
  skuCode: string;
  quantity: number;
  staffEmail: string | null;
  createdAt: string;
  voided: boolean;
};
export type FulfilmentTask = {
  orderKey: string;
  orderStatus: string;
  orderFulfilmentStatus: string;
  eligible: boolean;
  task: {
    status: string;
    assigneeStaffId: number | null;
    assigneeEmail: string | null;
    version: number;
    claimedAt: string | null;
    pickedAt: string | null;
    packedAt: string | null;
  };
  lines: FulfilmentLine[];
  scans: FulfilmentScanRow[];
  shipmentHref: string | null;
};
export type FulfilmentScanResult = { view: FulfilmentTask; line: FulfilmentLine; replay: boolean };

export type PickListRow = { listKey: string; createdAt: string; createdByEmail: string | null; orderCount: number };
export type PickListCreated = { listKey: string; orderCount: number; skipped: { orderKey: string; reason: string }[] };
export type PickList = {
  listKey: string;
  createdAt: string;
  createdByEmail: string | null;
  orders: { orderKey: string; taskStatus: string; assigneeEmail: string | null }[];
  dropped: { orderKey: string; reason: string }[];
  lines: { skuCode: string; productName: string; barcode: string | null; totalQuantity: number; orders: { orderKey: string; quantity: number }[] }[];
};

export type BulkResult = { key: string; ok: boolean; reason: string | null };
export type BulkResponse = { succeeded: number; failed: number; results: BulkResult[] };
export type StaffOption = { id: number; email: string; displayName: string | null };
