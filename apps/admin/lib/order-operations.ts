export const orderStatus: Record<string,string> = { PAID: "Ödendi", AWAITING_PAYMENT: "Ödeme bekliyor", PAYMENT_REVIEW: "Ödeme inceleniyor", CANCELLED: "İptal edildi", EXPIRED: "Süresi doldu", PENDING: "Bekliyor", UNFULFILLED: "Hazırlanmadı", PREPARING: "Hazırlanıyor", SHIPPED: "Kargoda", DELIVERED: "Teslim edildi" };
export const returnStatus: Record<string,string> = { SUBMITTED: "İnceleme bekliyor", APPROVED: "Onaylandı", REJECTED: "Reddedildi", RECEIVED: "Teslim alındı", WITHDRAWN: "Geri çekildi" };
export const returnReason: Record<string,string> = { DAMAGED: "Hasarlı ürün", WRONG_ITEM: "Yanlış ürün", NOT_AS_EXPECTED: "Beklentimi karşılamadı", OTHER: "Diğer" };
export type ReturnRequest = { returnKey:string; orderKey:string; reason:string; comment:string; status:string; version:number; refundStatus:string; refundEnabled:boolean; createdAt:string; lines:{lineNo:number;productName:string;skuCode:string;quantity:number}[]; events:{status:string;actorType:string;message:string;createdAt:string}[] };
export type OrderPage = {items:{orderKey:string;email:string;status:string;fulfilmentStatus:string;grandTotal:number;createdAt:string;assigneeEmail?:string|null;assignmentVersion?:number}[];total:number;page:number;size:number};
export type ReturnQueue = {items:{returnKey:string;orderKey:string;status:string;reason:string;createdAt:string;version?:number}[];total:number;page:number;size:number};
export type OrderOperations = {
 customerEmail:string;
 detail:{order:{orderKey:string;status:string;fulfilmentStatus:string;grandTotal:number;createdAt:string};lines:{lineNo:number;productName:string;skuCode:string;quantity:number;gross:number;saleUnit?:string|null;packageQuantity?:number|null}[];events:{eventType:string;message:string;actorType:string;createdAt:string}[];shipments:{id:number;carrierName:string;trackingNumber:string|null;status:string}[];invoice:{message:string}};
 addresses:{shipping:Record<string,unknown>;billing:Record<string,unknown>};
 assignment:{staffId:number|null;email:string|null;version:number};notes:{id:number;staffEmail:string|null;body:string;createdAt:string}[];
 payments:{status:string;amount:number;currency:string;createdAt:string}[];
 returns:{requests:ReturnRequest[]};
};
