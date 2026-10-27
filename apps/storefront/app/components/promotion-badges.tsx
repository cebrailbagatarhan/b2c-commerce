import type { ProductPromotionBadge } from "@/lib/catalog-data";
import styles from "./promotion-badges.module.css";

/**
 * "X al Y öde" badges on the product detail page. Rendered only for rules that are active right
 * now (the API never returns inactive ones); there is deliberately no countdown or stock claim.
 */
export function PromotionBadges({ badges }: { badges: ProductPromotionBadge[] }) {
  if (!badges.length) return null;
  return (
    <ul className={styles.list} aria-label="Ürün kampanyaları">
      {badges.map((badge) => (
        <li className={styles.badge} key={badge.id} data-testid="promotion-badge">
          <strong>{badge.label}</strong>
          <span>{badge.name}</span>
        </li>
      ))}
    </ul>
  );
}
