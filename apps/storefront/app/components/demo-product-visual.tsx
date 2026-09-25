import type { DemoVisualKind } from "@/lib/demo-catalog";

export function DemoProductVisual({ kind, tone = "mint", compact = false }: { kind: DemoVisualKind; tone?: string; compact?: boolean }) {
  const common = {
    className: `demo-product-visual demo-product-visual--${tone} ${compact ? "demo-product-visual--compact" : ""}`.trim(),
    viewBox: "0 0 420 360",
    role: "img" as const,
    "aria-label": "Demo ürün görseli",
  };

  if (kind === "headphones") return (
    <svg {...common}>
      <path className="demo-ink" d="M126 196v-34c0-60 38-102 84-102s84 42 84 102v34" fill="none" strokeWidth="28" strokeLinecap="round"/>
      <rect className="demo-fill" x="92" y="173" width="62" height="116" rx="28"/>
      <rect className="demo-fill" x="266" y="173" width="62" height="116" rx="28"/>
      <path className="demo-accent" d="M154 256c27 24 85 24 112 0" fill="none" strokeWidth="9" strokeLinecap="round"/>
    </svg>
  );
  if (kind === "keyboard") return (
    <svg {...common}>
      <rect className="demo-fill" x="54" y="91" width="312" height="184" rx="24"/>
      {Array.from({length: 5}).map((_, r) => Array.from({length: 9}).map((__, c) => (
        <rect key={`${r}-${c}`} className={r === 4 && c > 2 && c < 7 ? "demo-accent-fill" : "demo-key"} x={77+c*31} y={116+r*27} width={r === 4 && c === 3 ? 82 : 22} height="18" rx="5"/>
      )))}
    </svg>
  );
  if (kind === "organizer") return (
    <svg {...common}>
      <rect className="demo-fill" x="82" y="123" width="256" height="158" rx="28"/>
      <path className="demo-line" d="M82 190h256M165 123v158M256 190v91" fill="none" strokeWidth="7"/>
      <rect className="demo-accent-fill" x="187" y="74" width="50" height="116" rx="14"/>
      <rect className="demo-key" x="247" y="95" width="26" height="95" rx="10"/>
    </svg>
  );
  if (kind === "lamp") return (
    <svg {...common}>
      <ellipse className="demo-shadow" cx="215" cy="291" rx="104" ry="18"/>
      <rect className="demo-fill" x="170" y="270" width="94" height="20" rx="10"/>
      <path className="demo-ink" d="M218 272V140l-58-50" fill="none" strokeWidth="14" strokeLinecap="round"/>
      <path className="demo-fill" d="M111 76h104l-17 72H94z"/>
      <circle className="demo-accent-fill" cx="153" cy="136" r="12"/>
    </svg>
  );
  if (kind === "notebook") return (
    <svg {...common}>
      <rect className="demo-fill" x="112" y="55" width="198" height="250" rx="18"/>
      <rect className="demo-paper" x="132" y="72" width="158" height="216" rx="10"/>
      {Array.from({length: 8}).map((_, i) => <path key={i} className="demo-line" d={`M151 ${111+i*20}h119`} fill="none" strokeWidth="3"/>)}
      {Array.from({length: 8}).map((_, i) => <circle key={i} className="demo-accent-fill" cx="111" cy={84+i*28} r="7"/>)}
    </svg>
  );
  if (kind === "markers") return (
    <svg {...common}>
      {[0,1,2,3,4,5].map((i) => <g key={i} transform={`translate(${90+i*42} ${55+i%2*24}) rotate(${-10+i*4} 20 140)`}><rect className={i%2 ? "demo-fill" : "demo-accent-fill"} width="34" height="218" rx="14"/><rect className="demo-paper" x="7" y="18" width="20" height="34" rx="5"/></g>)}
    </svg>
  );
  if (kind === "dryer") return (
    <svg {...common}>
      <path className="demo-fill" d="M103 112c0-34 27-61 61-61h104c34 0 61 27 61 61s-27 61-61 61H164c-34 0-61-27-61-61Z"/>
      <path className="demo-ink" d="M226 163l-37 136h-55l24-142" fill="none" strokeWidth="34" strokeLinejoin="round"/>
      <path className="demo-accent" d="M285 87h52M285 112h67M285 137h52" fill="none" strokeWidth="8" strokeLinecap="round"/>
    </svg>
  );
  if (kind === "care") return (
    <svg {...common}>
      <rect className="demo-fill" x="91" y="122" width="72" height="170" rx="22"/>
      <rect className="demo-paper" x="105" y="81" width="44" height="63" rx="10"/>
      <rect className="demo-accent-fill" x="181" y="95" width="68" height="197" rx="25"/>
      <rect className="demo-key" x="270" y="144" width="58" height="148" rx="20"/>
      <path className="demo-line" d="M199 142h32M284 183h31" fill="none" strokeWidth="8" strokeLinecap="round"/>
    </svg>
  );
  if (kind === "backpack") return (
    <svg {...common}>
      <path className="demo-fill" d="M124 145c0-49 38-88 86-88s86 39 86 88v124c0 24-20 44-44 44h-84c-24 0-44-20-44-44V145Z"/>
      <path className="demo-ink" d="M166 87V62c0-19 19-35 44-35s44 16 44 35v25" fill="none" strokeWidth="12" strokeLinecap="round"/>
      <rect className="demo-accent-fill" x="153" y="205" width="114" height="73" rx="24"/>
      <path className="demo-line" d="M145 161h130" fill="none" strokeWidth="7"/>
    </svg>
  );
  if (kind === "blocks") return (
    <svg {...common}>
      <rect className="demo-fill" x="82" y="166" width="112" height="112" rx="18"/>
      <rect className="demo-accent-fill" x="187" y="111" width="104" height="167" rx="18"/>
      <rect className="demo-key" x="277" y="171" width="73" height="107" rx="18"/>
      <circle className="demo-paper" cx="116" cy="166" r="13"/><circle className="demo-paper" cx="160" cy="166" r="13"/>
      <circle className="demo-paper" cx="218" cy="111" r="13"/><circle className="demo-paper" cx="258" cy="111" r="13"/>
    </svg>
  );
  if (kind === "bottle") return (
    <svg {...common}>
      <rect className="demo-fill" x="151" y="77" width="118" height="234" rx="48"/>
      <rect className="demo-ink-fill" x="172" y="43" width="76" height="54" rx="17"/>
      <path className="demo-accent" d="M184 171c34 24 56 24 86 1" fill="none" strokeWidth="9" strokeLinecap="round"/>
    </svg>
  );
  return (
    <svg {...common}>
      <ellipse className="demo-shadow" cx="210" cy="282" rx="134" ry="21"/>
      <rect className="demo-fill" x="82" y="115" width="256" height="132" rx="66" transform="rotate(-8 210 181)"/>
      <path className="demo-accent" d="M105 231c80-14 161-26 232-35" fill="none" strokeWidth="10" strokeLinecap="round"/>
      <rect className="demo-ink-fill" x="261" y="229" width="57" height="28" rx="14"/>
    </svg>
  );
}
