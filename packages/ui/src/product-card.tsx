import type { ReactNode } from "react";
import { Button } from "./button";
import { HeartIcon } from "./icons";

export type ProductCardProps = {
  brand?: string;
  title: string;
  price: string;
  previousPrice?: string;
  badge?: string;
  rating?: string;
  media?: ReactNode;
  onAdd?: () => void;
};

export function ProductCard({ brand, title, price, previousPrice, badge, rating, media, onAdd }: ProductCardProps) {
  return (
    <article className="h29-product-card">
      <div className="h29-product-card__media">
        {media ?? <span className="h29-product-card__placeholder" aria-label="Ürün görseli alanı">29H</span>}
        {badge && <span className="h29-badge">{badge}</span>}
        <button className="h29-icon-button h29-product-card__favorite" type="button" aria-label="Favorilere ekle">
          <HeartIcon />
        </button>
      </div>
      <div className="h29-product-card__content">
        {brand && <span className="h29-product-card__brand">{brand}</span>}
        <h3>{title}</h3>
        {rating && <span className="h29-product-card__rating" aria-label={`Puan ${rating}`}>★ {rating}</span>}
        <div className="h29-product-card__price">
          <strong>{price}</strong>
          {previousPrice && <del>{previousPrice}</del>}
        </div>
        <Button size="sm" onClick={onAdd}>Sepete ekle</Button>
      </div>
    </article>
  );
}
