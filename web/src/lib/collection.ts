// Pure collection operations. Same semantics as CardRepository on iOS/Android:
// copies are tracked per (card, condition); quantities must be positive.
import { matchesQuery } from './search';
import type { Card, Condition, OwnedCard } from './types';

export function quantityOf(owned: OwnedCard[], cardId: string, condition?: Condition): number {
  return owned
    .filter((o) => o.cardId === cardId && (condition === undefined || o.condition === condition))
    .reduce((sum, o) => sum + o.quantity, 0);
}

/** Adds `quantity` copies (> 0) in `condition`, merging with an existing entry for that condition only. */
export function addOwned(
  owned: OwnedCard[],
  cardId: string,
  condition: Condition,
  quantity = 1,
  now = new Date().toISOString(),
): OwnedCard[] {
  if (!Number.isInteger(quantity) || quantity <= 0) throw new RangeError('quantity must be a positive integer');
  const i = owned.findIndex((o) => o.cardId === cardId && o.condition === condition);
  if (i === -1) return [...owned, { cardId, condition, quantity, dateAdded: now }];
  return owned.map((o, j) => (j === i ? { ...o, quantity: o.quantity + quantity } : o));
}

/** Sets the copies in one condition; 0 or less removes that entry. */
export function setOwnedQuantity(
  owned: OwnedCard[],
  cardId: string,
  condition: Condition,
  quantity: number,
  now = new Date().toISOString(),
): OwnedCard[] {
  const rest = owned.filter((o) => !(o.cardId === cardId && o.condition === condition));
  if (quantity <= 0) return rest;
  const existing = owned.find((o) => o.cardId === cardId && o.condition === condition);
  if (!existing) return [...owned, { cardId, condition, quantity: Math.floor(quantity), dateAdded: now }];
  return owned.map((o) => (o === existing ? { ...o, quantity: Math.floor(quantity) } : o));
}

/** Card ID -> total copies across conditions. */
export function totalsByCard(owned: OwnedCard[]): Map<string, number> {
  const totals = new Map<string, number>();
  for (const o of owned) totals.set(o.cardId, (totals.get(o.cardId) ?? 0) + o.quantity);
  return totals;
}

export type CollectionSort = 'recent' | 'number' | 'name';

/**
 * The Collection page's rows: owned entries whose card matches `query`,
 * sorted by most recently added, card number (then condition) or name (then
 * number). Same as `CollectionList` on iOS.
 */
export function collectionRows(
  owned: OwnedCard[],
  cardsById: Map<string, Card>,
  query: string,
  sort: CollectionSort,
): Array<{ entry: OwnedCard; card: Card }> {
  const rows = owned
    .map((entry) => ({ entry, card: cardsById.get(entry.cardId) }))
    .filter((r): r is { entry: OwnedCard; card: Card } => !!r.card && matchesQuery(r.card, query));
  return rows.sort((a, b) => {
    if (sort === 'recent') return b.entry.dateAdded.localeCompare(a.entry.dateAdded);
    if (sort === 'name') return a.card.name.localeCompare(b.card.name) || a.card.id.localeCompare(b.card.id);
    return a.card.id.localeCompare(b.card.id) || a.entry.condition.localeCompare(b.entry.condition);
  });
}
