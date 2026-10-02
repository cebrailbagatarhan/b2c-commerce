import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ReturnsScreen } from "../../_components/returns-screen";
export const metadata:Metadata={title:"İade talepleri | 29 Harf AVM Yönetim"};
export default function Page(){return <AdminAccess section="returns"><ReturnsScreen/></AdminAccess>;}
