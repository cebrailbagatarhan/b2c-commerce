import "./help-faq.css";
import { HelpFaqSearch } from "@/app/components/help-faq-search";
import { canonicalUrl } from "@/lib/seo";
import { StoreHeader } from "@/app/components/store-header";

export const metadata = { title: "Yardım merkezi", ...(canonicalUrl("/yardim") ? { alternates: { canonical: canonicalUrl("/yardim")! } } : {}) };

export default function HelpPage() {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className="account-page">
        <header className="search-heading">
          <span>Destek</span>
          <h1>Yardım merkezi</h1>
          <p>Mağaza kullanımı, hesap, sepet ve sipariş akışıyla ilgili temel bilgiler.</p>
        </header>
        <HelpFaqSearch />
      </main>
    </>
  );
}
