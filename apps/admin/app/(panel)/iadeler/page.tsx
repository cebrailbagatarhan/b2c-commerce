import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ReturnsScreen } from "../../_components/returns-screen";
export const metadata:Metadata={title:`İade talepleri | ${brand.name} Yönetim`};
export default function Page(){return <AdminAccess section="returns"><ReturnsScreen/></AdminAccess>;}
