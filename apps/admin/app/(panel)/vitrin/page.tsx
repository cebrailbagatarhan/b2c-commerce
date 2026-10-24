import { brand } from "@29harf/ui/brand";
import { AdminAccess } from "../../_components/admin-shell";
import { EditorialScreen } from "../../_components/editorial-screen";
export const metadata = { title: `Vitrin | ${brand.name} Yönetim` };
export default function Page() { return <AdminAccess section="editorial"><EditorialScreen /></AdminAccess>; }
