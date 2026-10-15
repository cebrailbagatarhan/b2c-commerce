import { starsLabel } from "@/lib/product-review-rules";
import styles from "./product-review.module.css";

/** Five-star display for a whole-number rating or a one-decimal average. Decorative glyphs, text alternative included. */
export function RatingStars({ value, label }: { value: number; label?: string }) {
  const rounded = Math.max(0, Math.min(5, Math.round(value)));
  return (
    <span className={styles.stars} role="img" aria-label={label ?? starsLabel(rounded)}>
      <span aria-hidden="true" className={styles.starsFilled}>{"★".repeat(rounded)}</span>
      <span aria-hidden="true" className={styles.starsEmpty}>{"☆".repeat(5 - rounded)}</span>
    </span>
  );
}
