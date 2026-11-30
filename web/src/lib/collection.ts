// Pure collection operations. Same semantics as CardRepository on iOS/Android:
// copies are tracked per (card, condition, printing); quantities must be positive.
//
// `cardId` is always the base card ID, so totals, stats, deck building and
// Quick buy count every printing of a card. `printing` tells standard and
// alternate arts apart: a printing ID (`OP01-001_p1`), or absent for the
// standard art. Functions take the printing as a printing ID, where the base
// card ID (or undefined) means the standard art.
import { printingLabel, printingRank } from './printings';
import { matchesQuery } from './search';
import type { Card, Condition, OwnedCard } from './types';

/** The printing an entry is: its printing ID, or the card ID for the standard art. */
export function printingOfEntry(o: Pick<OwnedCard, 'cardId' | 'printing'>): string {
  return o.printing ?? o.cardId;
}

function matches(o: OwnedCard, cardId: string, condition: Condition, printing: string): boolean {
  return o.cardId === cardId && o.condition === condition && printingOfEntry(o) === printing;
}

/** Copies of a card, optionally only in one condition and/or one printing. */
export function quantityOf(owned: OwnedCard[], cardId: string, condition?: Condition, printing?: string): number {
  return owned
    .filter(
      (o) =>
        o.cardId === cardId &&
        (condition === undefined || o.condition === condition) &&
        (printing === undefined || printingOfEntry(o) === printing),
    )
    .reduce((sum, o) => sum + o.quantity, 0);
}

function newEntry(cardId: string, condition: Condition, printing: string, quantity: number, dateAdded: string): OwnedCard {
  const entry: OwnedCard = { cardId, condition, quantity, dateAdded };
  if (printing !== cardId) entry.printing = printing;
  return entry;
}

/**
 * Adds `quantity` copies (> 0) in `condition` and `printing` (standard art by
 * default), merging with an existing entry for that condition and printing only.
 */
export function addOwned(
  owned: OwnedCard[],
  cardId: string,
  condition: Condition,
  quantity = 1,
  now = new Date().toISOString(),
  printing: string = cardId,
): OwnedCard[] {
  if (!Number.isInteger(quantity) || quantity <= 0) throw new RangeError('quantity must be a positive integer');
  const i = owned.findIndex((o) => matches(o, cardId, condition, printing));
  if (i === -1) return [...owned, newEntry(cardId, condition, printing, quantity, now)];
  return owned.map((o, j) => (j === i ? { ...o, quantity: o.quantity + quantity } : o));
}

/** Sets the copies in one condition and printing (standard art by default); 0 or less removes that entry. */
export function setOwnedQuantity(
  owned: OwnedCard[],
  cardId: string,
  condition: Condition,
  quantity: number,
  now = new Date().toISOString(),
  printing: string = cardId,
): OwnedCard[] {
  const rest = owned.filter((o) => !matches(o, cardId, condition, printing));
  if (quantity <= 0) return rest;
  const existing = owned.find((o) => matches(o, cardId, condition, printing));
  if (!existing) return [...owned, newEntry(cardId, condition, printing, Math.floor(quantity), now)];
  return owned.map((o) => (o === existing ? { ...o, quantity: Math.floor(quantity) } : o));
}

/** Card ID -> total copies across conditions and printings. */
export function totalsByCard(owned: OwnedCard[]): Map<string, number> {
  const totals = new Map<string, number>();
  for (const o of owned) totals.set(o.cardId, (totals.get(o.cardId) ?? 0) + o.quantity);
  return totals;
}

/** Printing ID -> copies of one card (across conditions), for printings that have any. */
export function quantitiesByPrinting(owned: OwnedCard[], cardId: string): Map<string, number> {
  const totals = new Map<string, number>();
  for (const o of owned) {
    if (o.cardId !== cardId) continue;
    const p = printingOfEntry(o);
    totals.set(p, (totals.get(p) ?? 0) + o.quantity);
  }
  return totals;
}

export interface PrintingSplit {
  standard: number;
  alternate: number;
  total: number;
  /** How many different printings have copies. */
  printings: number;
}

/**
 * Card ID -> copies split into standard and alternate art (reprints count as
 * alternate art), with the total across both.
 */
export function printingSplits(owned: OwnedCard[]): Map<string, PrintingSplit> {
  const splits = new Map<string, PrintingSplit>();
  const seen = new Map<string, Set<string>>();
  for (const o of owned) {
    const s = splits.get(o.cardId) ?? { standard: 0, alternate: 0, total: 0, printings: 0 };
    if (printingOfEntry(o) === o.cardId) s.standard += o.quantity;
    else s.alternate += o.quantity;
    s.total += o.quantity;
    const printings = seen.get(o.cardId) ?? new Set<string>();
    printings.add(printingOfEntry(o));
    seen.set(o.cardId, printings);
    s.printings = printings.size;
    splits.set(o.cardId, s);
  }
  return splits;
}

/** "Total 3 · 1 standard · 2 alt art". */
export function splitSummary(split: PrintingSplit): string {
  return `Total ${split.total} · ${split.standard} standard · ${split.alternate} alt art`;
}

/** "Near Mint" for the standard art, "Parallel 1 · Near Mint" for others. */
export function entryLabel(o: Pick<OwnedCard, 'cardId' | 'condition' | 'printing'>): string {
  const p = printingOfEntry(o);
  return p === o.cardId ? o.condition : `${printingLabel(p)} · ${o.condition}`;
}

export type CollectionSort = 'recent' | 'number' | 'name';

/** Which printings the Collection page lists. Reprints count as alternate art. */
export type PrintingFilter = 'all' | 'standard' | 'alternate';

export function matchesPrintingFilter(o: Pick<OwnedCard, 'cardId' | 'printing'>, filter: PrintingFilter): boolean {
  if (filter === 'all') return true;
  return (printingOfEntry(o) === o.cardId) === (filter === 'standard');
}

/**
 * The Collection page's rows: owned entries whose card matches `query` and
 * whose printing matches `filter`, sorted by most recently added, card number
 * (then printing, then condition) or name (then number, printing). Same as
 * `CollectionList` on iOS.
 */
export function collectionRows(
  owned: OwnedCard[],
  cardsById: Map<string, Card>,
  query: string,
  sort: CollectionSort,
  filter: PrintingFilter = 'all',
): Array<{ entry: OwnedCard; card: Card }> {
  const rows = owned
    .filter((entry) => matchesPrintingFilter(entry, filter))
    .map((entry) => ({ entry, card: cardsById.get(entry.cardId) }))
    .filter((r): r is { entry: OwnedCard; card: Card } => !!r.card && matchesQuery(r.card, query));
  const byPrinting = (a: OwnedCard, b: OwnedCard) => printingRank(printingOfEntry(a)) - printingRank(printingOfEntry(b));
  return rows.sort((a, b) => {
    if (sort === 'recent') return b.entry.dateAdded.localeCompare(a.entry.dateAdded);
    if (sort === 'name')
      return a.card.name.localeCompare(b.card.name) || a.card.id.localeCompare(b.card.id) || byPrinting(a.entry, b.entry);
    return a.card.id.localeCompare(b.card.id) || byPrinting(a.entry, b.entry) || a.entry.condition.localeCompare(b.entry.condition);
  });
}
