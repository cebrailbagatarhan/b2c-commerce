export const dynamic = "force-dynamic";

export function GET() {
  return Response.json(
    { status: "ok", service: "admin" },
    { status: 200, headers: { "Cache-Control": "no-store" } },
  );
}
