import { brandMarkDataUri } from "./brand-mark";
import type { HTMLAttributes } from "react";

export type BrandLogoProps = HTMLAttributes<HTMLSpanElement> & {
  compact?: boolean;
};

export function BrandLogo({ compact = false, className = "", ...props }: BrandLogoProps) {
  return (
    <span className={`h29-brand ${compact ? "h29-brand--compact" : ""} ${className}`.trim()} role="img" aria-label="29 Harf AVM" {...props}>
      <span className="h29-brand__mark" aria-hidden="true"><img src={brandMarkDataUri} alt="" width={1536} height={591} /></span>
      {!compact && (
        <span className="h29-brand__word">
          <strong>HARF</strong>
          <small>AVM</small>
        </span>
      )}
    </span>
  );
}
