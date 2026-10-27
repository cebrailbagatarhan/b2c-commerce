import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { OrderOperationsScreen } from "../../../_components/order-operations-screen";
export const metadata:Metadata={title:`Sipariş detayı | ${brand.name} Yönetim`};
export default async function Page({params}:{params:Promise<{orderKey:string}>}) {
 const {orderKey}=await params;
 return <AdminAccess section="orders"><OrderOperationsScreen key={orderKey} orderKey={orderKey}/></AdminAccess>;
}
