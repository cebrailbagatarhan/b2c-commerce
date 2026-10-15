import { StoreProductCard } from "@/app/components/store-product-card";
import { loadAlsoBought } from "@/lib/also-bought-data";
import { shelfItems } from "@/lib/also-bought";
import { summaryToProduct } from "@/lib/catalog-data";
import { loadProductRatings } from "@/lib/product-rating-server";

/**
 * "Bunu alanlar bunları da aldı": products that real customers bought in the same paid order (computed by the API,
 * never padded with filler). Ratings are rendered on the server with the same loader as the other product cards, so
 * the stars are in the first paint. The section is omitted when there is not enough data or the endpoint fails.
 */
export async function AlsoBoughtShelf({ slug }: { slug: string }) {
  const items = shelfItems(await loadAlsoBought(slug));
  if (items.length === 0) return null;
  const products = items.map((item) => summaryToProduct(item));
  const ratings = await loadProductRatings(products);
  return (
    <section className="market-section" aria-labelledby="also-bought-title" data-testid="also-bought">
      <div className="market-section__title"><div><span>Gerçek siparişlerden</span><h2 id="also-bought-title">Bunu alanlar bunları da aldı</h2></div></div>
      <div className="product-rail product-rail--related">
        {products.map((product) => <StoreProductCard product={product} ratings={ratings} key={product.id} />)}
      </div>
    </section>
  );
}
