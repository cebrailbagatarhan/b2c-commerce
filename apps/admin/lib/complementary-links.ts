/** Pure list helpers for the complementary-products editor (order, cap, duplicates). */

export const MAX_COMPLEMENTARY = 12;

export type ComplementaryLink = {
  productId: number;
  slug: string;
  name: string;
  publicationStatus: string;
  active: boolean;
  position: number;
  visibleOnStore: boolean;
};

/** Returns the same array instance when nothing changes (full, duplicate or the product itself). */
export function addLink(links: ComplementaryLink[], item: ComplementaryLink, ownProductId: number): ComplementaryLink[] {
  if (item.productId === ownProductId) return links;
  if (links.length >= MAX_COMPLEMENTARY) return links;
  if (links.some(link => link.productId === item.productId)) return links;
  return [...links, item];
}

export function removeLink(links: ComplementaryLink[], productId: number): ComplementaryLink[] {
  return links.filter(link => link.productId !== productId);
}

export function moveLink(links: ComplementaryLink[], index: number, delta: -1 | 1): ComplementaryLink[] {
  const target = index + delta;
  if (index < 0 || index >= links.length || target < 0 || target >= links.length) return links;
  const next = [...links];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}

export function sameOrder(a: ComplementaryLink[], b: ComplementaryLink[]): boolean {
  return a.length === b.length && a.every((link, index) => link.productId === b[index].productId);
}
