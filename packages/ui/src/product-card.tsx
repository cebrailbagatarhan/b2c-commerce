import { brand as storeBrand } from "./brand";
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
  href?: string;
  ctaLabel?: string;
  favoriteControl?: ReactNode;
};

export function ProductCard({ brand, title, price, previousPrice, badge, rating, media, onAdd, href, ctaLabel = "Sepete ekle", favoriteControl }: ProductCardProps) {
  const titleNode = href ? <a className="h29-product-card__title-link" href={href}>{title}</a> : title;

  return (
    <article className="h29-product-card">
      <div className="h29-product-card__media">
        {href ? <a className="h29-product-card__media-link" href={href} aria-label={`${title} ürününü incele`}>{media ?? <span className="h29-product-card__placeholder" aria-label="Ürün görseli alanı">{storeBrand.initials}</span>}</a> : (media ?? <span className="h29-product-card__placeholder" aria-label="Ürün görseli alanı">{storeBrand.initials}</span>)}
        {badge && <span className="h29-badge">{badge}</span>}
        {favoriteControl ?? <span className="h29-product-card__favorite h29-product-card__favorite--disabled" aria-hidden="true"><HeartIcon /></span>}
      </div>
      <div className="h29-product-card__content">
        {brand && <span className="h29-product-card__brand">{brand}</span>}
        <h3>{titleNode}</h3>
        {rating && <span className="h29-product-card__rating" aria-label={`Puan ${rating}`}>★ {rating}</span>}
        <div className="h29-product-card__price">
          <strong>{price}</strong>
          {previousPrice && <del>{previousPrice}</del>}
        </div>
        {href ? <a className="h29-button h29-button--secondary h29-button--sm h29-product-card__cta" href={href}>{ctaLabel}</a> : <Button size="sm" onClick={onAdd}>{ctaLabel}</Button>}
      </div>
    </article>
  );
}
