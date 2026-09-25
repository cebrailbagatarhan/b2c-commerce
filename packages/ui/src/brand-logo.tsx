import type { HTMLAttributes } from "react";

export type BrandLogoProps = HTMLAttributes<HTMLSpanElement> & {
  compact?: boolean;
};

export function BrandLogo({ compact = false, className = "", ...props }: BrandLogoProps) {
  return (
    <span className={`h29-brand ${compact ? "h29-brand--compact" : ""} ${className}`.trim()} aria-label="29 Harf AVM" {...props}>
      <span className="h29-brand__mark">29</span>
      {!compact && (
        <span className="h29-brand__word">
          <strong>HARF</strong>
          <small>AVM</small>
        </span>
      )}
    </span>
  );
}
