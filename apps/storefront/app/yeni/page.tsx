import { redirect } from "next/navigation";

export default function LegacyNewRedirect() {
  redirect("/arama?sort=newest");
}
