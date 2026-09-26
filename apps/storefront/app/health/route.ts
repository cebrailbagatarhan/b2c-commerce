export const dynamic = "force-dynamic";

export function GET() {
  return Response.json(
    { status: "ok", service: "storefront" },
    { status: 200, headers: { "Cache-Control": "no-store" } },
  );
}
