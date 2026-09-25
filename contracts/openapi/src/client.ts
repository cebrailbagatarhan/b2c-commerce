import createClient from "openapi-fetch";
import type { paths } from "./schema";

export function createCommerceClient(baseUrl: string) {
  return createClient<paths>({ baseUrl });
}
