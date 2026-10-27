import { brand } from "./brand";
import { brandMarkFontSize } from "./brand-mark";
import type { HTMLAttributes } from "react";

export type BrandLogoProps = HTMLAttributes<HTMLSpanElement> & {
  compact?: boolean;
};

/** Neutral placeholder mark (brand initials) plus the short brand name. Name and initials come from ./brand. */
export function BrandLogo({ compact = false, className = "", ...props }: BrandLogoProps) {
  return (
    <span className={`h29-brand ${compact ? "h29-brand--compact" : ""} ${className}`.trim()} role="img" aria-label={brand.name} {...props}>
      <span className="h29-brand__mark" aria-hidden="true">
        <svg viewBox="0 0 64 64" width="100%" height="100%" focusable="false">
          <text x="32" y="32" dy=".35em" textAnchor="middle" fontSize={brandMarkFontSize(brand.initials)} fontWeight="700" fill="#ffffff">{brand.initials}</text>
        </svg>
      </span>
      {!compact && (
        <span className="h29-brand__word">
          <strong>{brand.shortName}</strong>
        </span>
      )}
    </span>
  );
}
