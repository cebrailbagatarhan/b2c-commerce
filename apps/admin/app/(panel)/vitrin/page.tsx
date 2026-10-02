import { AdminAccess } from "../../_components/admin-shell";
import { EditorialScreen } from "../../_components/editorial-screen";
export const metadata = { title: "Vitrin | 29 Harf AVM Yönetim" };
export default function Page() { return <AdminAccess section="editorial"><EditorialScreen /></AdminAccess>; }
