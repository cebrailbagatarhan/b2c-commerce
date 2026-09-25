import { redirect } from "next/navigation";

export default function LegacyNewPurchasesRedirect() {
  redirect("/arama?sort=newest");
}
