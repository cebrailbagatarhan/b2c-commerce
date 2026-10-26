/** Public help-center questions; kept independent of React for unit testing. */
export type HelpFaq = { question: string; answer: string };

export const HELP_FAQS: HelpFaq[] = [
  { question: "Ürün nasıl aranır?", answer: "Üst arama alanından ürün adı, kategori veya marka ile arayabilirsin." },
  { question: "Favoriler nerede?", answer: "Giriş yaptıktan sonra Hesabım → Favoriler bölümünde saklanır." },
  { question: "Sepet kaybolur mu?", answer: "Sepetin sunucuda saklanır. Aynı tarayıcıda sayfayı yenilediğinde ürünlerin korunur. Tarayıcı çerezlerini silersen misafir sepetine erişimini kaybedebilirsin." },
  { question: "Sipariş takibi nasıl yapılır?", answer: "Sipariş oluşturulduktan sonra Hesabım → Siparişler bölümünden durum ve kargo bilgisi görüntülenir." },
];

function normalize(value: string): string {
  return value.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLocaleLowerCase("tr-TR").replace(/ı/g, "i");
}

/** Case/diacritic-insensitive AND search across questions and answers. */
export function filterHelpFaqs(faqs: readonly HelpFaq[], query: string): HelpFaq[] {
  const terms = normalize(query.trim()).split(/\s+/).filter(Boolean);
  if (terms.length === 0) return [...faqs];
  return faqs.filter(({ question, answer }) => {
    const text = normalize(`${question} ${answer}`);
    return terms.every((term) => text.includes(term));
  });
}
