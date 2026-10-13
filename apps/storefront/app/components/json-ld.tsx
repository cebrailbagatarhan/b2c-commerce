import { jsonLdString } from "@/lib/seo";

/** Server component. Content is JSON.stringify output with <, >, & escaped, never raw HTML. */
export function JsonLd({ data }: { data: unknown }) {
  return <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: jsonLdString(data) }} />;
}
