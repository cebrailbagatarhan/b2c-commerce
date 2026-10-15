export const refundStatusLabel: Record<string, string> = {
  REQUESTED: "Gönderilmeyi bekliyor",
  PENDING_APPROVAL: "Onay bekliyor",
  SUBMITTED: "Sağlayıcıda işleniyor",
  SUCCEEDED: "İade edildi",
  FAILED: "Başarısız",
};

export const goodwillReasons: Record<string, string> = {
  DELAYED_DELIVERY: "Teslimat gecikmesi",
  SERVICE_RECOVERY: "Hizmet hatası telafisi",
  PRICE_ADJUSTMENT: "Fiyat farkı düzeltmesi",
  OTHER: "Diğer",
};

export const approvalTypeLabel: Record<string, string> = {
  REFUND: "Para iadesi",
  STAFF_PASSWORD_RESET: "Personel parola sıfırlama",
  STAFF_ROLE_ESCALATION: "Personel ADMIN rolü verme",
  STAFF_TWO_FACTOR_RESET: "Personel 2FA sıfırlama",
};

export const approvalStatusLabel: Record<string, string> = {
  PENDING: "Bekliyor",
  APPROVED: "Onaylandı",
  REJECTED: "Reddedildi",
  EXPIRED: "Süresi doldu",
};

export type RefundLine = { lineNo: number; productName: string; skuCode: string; quantity: number; amount: number };

export type RefundView = {
  refundKey: string;
  kind: "RETURN" | "GOODWILL";
  status: string;
  amount: number;
  merchandiseAmount: number;
  shippingAmount: number;
  currency: string;
  reason: string;
  orderKey: string;
  returnKey: string | null;
  failureCode: string | null;
  failureMessage: string | null;
  needsAttention: boolean;
  attentionReason: string | null;
  attempts: number;
  approvalKey: string | null;
  requestedBy: string | null;
  approvedBy: string | null;
  version: number;
  createdAt: string;
  completedAt: string | null;
  lines: RefundLine[];
};

export type BreakdownLine = {
  lineNo: number;
  productName: string;
  skuCode: string;
  orderedQuantity: number;
  lineGross: number;
  returnQuantity: number;
  refundedQuantity: number;
  remainingQuantity: number;
  refundableAmount: number;
};

export type ReturnRefundContext = {
  returnKey: string;
  orderKey: string;
  returnStatus: string;
  eligible: boolean;
  message: string | null;
  providerEnabled: boolean;
  currency: string;
  capturedAmount: number;
  refundedAmount: number;
  remainingCap: number;
  shippingGross: number;
  shippingRefunded: boolean;
  includeShipping: boolean;
  merchandiseTotal: number;
  shippingTotal: number;
  total: number;
  exceedsCap: boolean;
  requiresApproval: boolean;
  approvalThreshold: number;
  lines: BreakdownLine[];
  refunds: RefundView[];
};

export type OrderRefunds = {
  orderKey: string;
  currency: string;
  capturedAmount: number;
  refundedAmount: number;
  remainingCap: number;
  providerEnabled: boolean;
  approvalThreshold: number;
  refunds: RefundView[];
};

export type Approval = {
  approvalKey: string;
  type: string;
  subjectRef: string;
  payload: Record<string, unknown>;
  amount: number | null;
  currency: string | null;
  status: "PENDING" | "APPROVED" | "REJECTED" | "EXPIRED";
  requestedByStaffId: number | null;
  requestedByEmail: string | null;
  decidedByStaffId: number | null;
  decidedByEmail: string | null;
  decisionNote: string | null;
  requestedAt: string;
  expiresAt: string;
  decidedAt: string | null;
  version: number;
};

export type ApprovalPage = { items: Approval[]; total: number; page: number; size: number };
export type ApprovalDecision = { approval: Approval; result: Record<string, unknown> };
