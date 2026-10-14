import { loadPublicQuestions } from "@/lib/product-qa-data";
import { QuestionList } from "./question-list";
import { AskQuestionForm } from "./ask-question-form";
import styles from "./product-qa.module.css";

/**
 * "Soru & Cevap" section of the product page. Only moderated questions are listed; answers always
 * come from 29 Harf staff. If the Q&A endpoint is empty or unavailable the page still renders.
 */
export async function ProductQuestions({ slug }: { slug: string }) {
  const page = await loadPublicQuestions(slug);
  return (
    <section className={styles.section} id="soru-cevap" aria-labelledby="soru-cevap-baslik">
      <div className={styles.heading}>
        <div>
          <span>Satıcıya sor</span>
          <h2 id="soru-cevap-baslik">Soru &amp; Cevap</h2>
        </div>
        {page && page.totalItems > 0 && <strong>{page.totalItems} soru</strong>}
      </div>
      <QuestionList slug={slug} initial={page} />
      <AskQuestionForm slug={slug} />
    </section>
  );
}
