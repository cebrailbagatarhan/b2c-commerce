import { brand } from "@29harf/ui/brand";
import { ProductPhoto } from "@/app/components/product-photo";
import { formatDemoPrice } from "@/lib/demo-catalog";
import { loadComplementary } from "@/lib/complementary-data";
import styles from "./store-extras.module.css";

/**
 * "Bununla birlikte kullanılır": products curated by store staff. Prices come fresh from the API
 * on every request; the section is omitted when the list is empty or the endpoint fails.
 */
export async function ComplementaryRail({ slug }: { slug: string }) {
  const items = await loadComplementary(slug);
  if (items.length === 0) return null;
  return (
    <section className={styles.rail} aria-labelledby="complementary-title">
      <div className={styles.railHead}>
        <h2 id="complementary-title">Bununla birlikte kullanılır</h2>
      </div>
      <ul className={styles.railList}>
        {items.map((item) => (
          <li className={styles.railItem} key={item.slug}>
            <a className={styles.railCard} href={`/urun/${encodeURIComponent(item.slug)}`}>
              <span className={styles.railMedia}>
                <ProductPhoto src={item.imageUrl ?? undefined} alt="" />
              </span>
              <span className={styles.railBrand}>{item.brand ?? brand.name}</span>
              <span className={styles.railName}>{item.name}</span>
              <span className={styles.railPrice}>{formatDemoPrice(Math.round(item.publicPrice * 100))}</span>
            </a>
          </li>
        ))}
      </ul>
    </section>
  );
}
