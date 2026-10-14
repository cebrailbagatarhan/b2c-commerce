import type { PublicReviewPage } from "@/lib/product-review-data";
import { distributionShare, formatAverage } from "@/lib/product-review-rules";
import { RatingStars } from "./rating-stars";
import { ReviewList } from "./review-list";
import { WriteReviewForm } from "./write-review-form";
import styles from "./product-review.module.css";

/**
 * "Değerlendirmeler" section of the product page. Only moderated reviews of real, delivered
 * purchases are listed and counted; there is no default rating. If the reviews endpoint failed
 * (page === null) the section degrades to a notice and the product page still renders.
 */
export function ProductReviews({ slug, page }: { slug: string; page: PublicReviewPage | null }) {
  const summary = page?.summary;
  const hasReviews = !!summary && summary.count > 0 && summary.average !== null;
  return (
    <section className={styles.section} id="degerlendirmeler" aria-labelledby="degerlendirmeler-baslik">
      <div className={styles.heading}>
        <div>
          <span>Doğrulanmış alışverişler</span>
          <h2 id="degerlendirmeler-baslik">Değerlendirmeler</h2>
        </div>
        {hasReviews && <strong>{summary.count} değerlendirme</strong>}
      </div>
      {hasReviews && summary.average !== null && (
        <div className={styles.summary}>
          <div className={styles.average}>
            <strong aria-label={`Ortalama puan 5 üzerinden ${formatAverage(summary.average)}`}>{formatAverage(summary.average)}</strong>
            <RatingStars value={summary.average} label={`5 üzerinden ${formatAverage(summary.average)} ortalama puan`} />
            <small>{summary.count} değerlendirme</small>
          </div>
          <ul className={styles.distribution} aria-label="Puan dağılımı">
            {[5, 4, 3, 2, 1].map((star) => {
              const count = summary.distribution?.[String(star)] ?? 0;
              return (
                <li key={star}>
                  <span>{star} yıldız</span>
                  <span className={styles.bar} aria-hidden="true"><span style={{ width: `${distributionShare(count, summary.count)}%` }} /></span>
                  <span>{count}</span>
                </li>
              );
            })}
          </ul>
        </div>
      )}
      <ReviewList slug={slug} initial={page} />
      <WriteReviewForm slug={slug} />
    </section>
  );
}
