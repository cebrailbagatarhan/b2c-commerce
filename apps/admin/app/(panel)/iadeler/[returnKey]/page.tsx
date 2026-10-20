import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../../_components/admin-shell";
import { ReturnDetailScreen } from "../../../_components/return-detail-screen";
export const metadata:Metadata={title:`İade detayı | ${brand.name} Yönetim`};
export default async function Page({params}:{params:Promise<{returnKey:string}>}){const {returnKey}=await params;return <AdminAccess section="returns"><ReturnDetailScreen key={returnKey} returnKey={returnKey}/></AdminAccess>;}
