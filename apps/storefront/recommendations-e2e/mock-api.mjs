// Tiny stand-in for the public catalog API used by playwright.recommendations.config.ts.
// It serves only what the "Bunu alanlar bunları da aldı" shelf and the "Son baktıkların" rail call.
// No credentials, no data of real customers: every product below is synthetic.
import { createServer } from "node:http";

const port = Number(process.env.MOCK_API_PORT ?? 8792);

const product = (slug, name, price, extra = {}) => ({
  slug, categorySlug: "kirtasiye", brand: "29 Harf Seçkisi", name, description: null,
  publicPrice: price, currency: "TRY", imageUrl: null, imageAlt: null, ...extra,
});

const catalog = {
  "daily-grid-defter": product("daily-grid-defter", "Daily Grid Spiralli Defter", 89.9),
  "uzun-adli-urun": product("uzun-adli-urun", "Çok uzun adlı, satır sonuna kadar taşmaya çalışan ve mutlaka birkaç satıra sarılması gereken deneme kalem seti", 249.5),
  "kalem-seti": product("kalem-seti", "Kalem Seti 12 Renk", 59),
  "soft-light-masa-lambasi": product("soft-light-masa-lambasi", "Soft Light Masa Lambası", 349),
  "compact-tr-klavye": product("compact-tr-klavye", "Compact TR Klavye", 499),
  "tek-urun": product("tek-urun", "Tek Başına Ürün", 10),
};

const alsoBought = {
  "studio-kablosuz-kulaklik": ["daily-grid-defter", "uzun-adli-urun", "kalem-seti"],
  // One product is not enough for a shelf: the page must render nothing.
  "compact-tr-klavye": ["tek-urun"],
};

const ratings = {
  "daily-grid-defter": { slug: "daily-grid-defter", count: 12, average: 4.5 },
  "kalem-seti": { slug: "kalem-seti", count: 3, average: 5 },
};

const server = createServer((request, response) => {
  const url = new URL(request.url ?? "/", `http://127.0.0.1:${port}`);
  const send = (status, body) => {
    response.writeHead(status, { "content-type": "application/json", "cache-control": "no-store" });
    response.end(JSON.stringify(body));
  };
  const slugs = (url.searchParams.get("slugs") ?? "").split(",").filter(Boolean);
  const also = url.pathname.match(/^\/api\/v1\/catalog\/products\/([a-z0-9-]+)\/also-bought$/);
  if (also) return send(200, (alsoBought[also[1]] ?? []).map((slug) => catalog[slug]));
  if (url.pathname === "/api/v1/catalog/ratings") return send(200, { items: slugs.map((slug) => ratings[slug]).filter(Boolean) });
  if (url.pathname === "/api/v1/catalog/products" && slugs.length > 0) {
    const items = slugs.map((slug) => catalog[slug]).filter(Boolean);
    return send(200, { items, page: 0, size: slugs.length, totalItems: items.length, totalPages: items.length ? 1 : 0 });
  }
  // Everything else behaves like an API that has nothing to say (the storefront already tolerates that).
  return send(404, { error: "not found" });
});

server.listen(port, "127.0.0.1", () => console.log(`mock catalog API on ${port}`));
