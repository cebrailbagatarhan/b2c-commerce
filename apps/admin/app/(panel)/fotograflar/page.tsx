import { AdminAccess } from "../../_components/admin-shell";
import { PhotoScreen } from "../../_components/photo-screen";
export const metadata = { title: "Fotoğraflar | 29 Harf AVM Yönetim" };
export default function Page() { return <AdminAccess section="photos"><PhotoScreen /></AdminAccess>; }
