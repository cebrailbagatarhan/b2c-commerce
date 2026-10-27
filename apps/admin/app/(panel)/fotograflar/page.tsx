import { brand } from "@29harf/ui/brand";
import { AdminAccess } from "../../_components/admin-shell";
import { PhotoScreen } from "../../_components/photo-screen";
export const metadata = { title: `Fotoğraflar | ${brand.name} Yönetim` };
export default function Page() { return <AdminAccess section="photos"><PhotoScreen /></AdminAccess>; }
