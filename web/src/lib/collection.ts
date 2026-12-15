// Pure collection operations. Same semantics as CardRepository /
// CollectionList on iOS.
//
// The collection counts copies per card and printing (standard vs. alternate
// art); card condition isn't tracked. `cardId` is always the base card ID, so
// totals, stats, deck building and Quick buy count every printing of a card.
// `printing` tells standard and alternate arts apart: a printing ID
// (`OP01-001_p1`), or absent for the standard art. Functions take the printing
// as a printing ID, where the base card ID (or undefined) means the standard art.
//
// Stored entries still carry a `condition` so backups stay readable by the
// Android app: new copies are saved as Near Mint, and older entries in other
// conditions are added together (and merged into one entry when edited).
//
// Graded copies (`grading` set, lib/grading.ts) count in totals, but the
// quantity setters here only touch raw copies, and Collection rows list each
// graded entry on its own.
import { printingRank } from './printings';
import { matchesQuery, matchesRarities } from './search';
import { gradingKey, type Grading } from './grading';
import type { Card, OwnedCard } from './types';

/** The printing an entry is: its printing ID, or the card ID for the standard art. */
export function printingOfEntry(o: Pick<OwnedCard, 'cardId' | 'printing'>): string {
  return o.printing ?? o.cardId;
}

/** A raw (ungraded) entry of this printing. */
function isPrinting(o: OwnedCard, cardId: string, printing: string): boolean {
  return !o.grading && o.cardId === cardId && printingOfEntry(o) === printing;
}

/** Copies of a card, graded ones included, optionally only of one printing. */
export function quantityOf(owned: OwnedCard[], cardId: string, printing?: string): number {
  return owned
    .filter((o) => o.cardId === cardId && (printing === undefined || printingOfEntry(o) === printing))
    .reduce((sum, o) => sum + o.quantity, 0);
}

/**
 * Sets the raw copies of one printing of a card (standard art by default); 0 or
 * less removes it. Its entries become a single one, which keeps the most
 * recent `dateAdded` so the card doesn't jump around in "Recently added".
 */
export function setOwnedQuantity(
  owned: OwnedCard[],
  cardId: string,
  quantity: number,
  printing: string = cardId,
  now = new Date().toISOString(),
): OwnedCard[] {
  const existing = owned.filter((o) => isPrinting(o, cardId, printing));
  if (quantity <= 0 || !Number.isFinite(quantity)) return owned.filter((o) => !isPrinting(o, cardId, printing));
  const dateAdded = existing.reduce((latest, o) => (o.dateAdded > latest ? o.dateAdded : latest), existing[0]?.dateAdded ?? now);
  const entry: OwnedCard = { cardId, condition: 'Near Mint', quantity: Math.floor(quantity), dateAdded };
  if (printing !== cardId) entry.printing = printing;
  if (existing.length === 0) return [...owned, entry];
  // The merged entry takes the place of the first old one.
  return owned.flatMap((o) => (o === existing[0] ? [entry] : isPrinting(o, cardId, printing) ? [] : [o]));
}

/**
 * Adds `delta` copies of one printing (standard art by default); a negative
 * delta removes copies, stopping at none. Browse's -4 / +4 buttons use it.
 * Same as `CardRepository.addOwnedCopies` on iOS.
 */
export function addOwnedCopies(
  owned: OwnedCard[],
  cardId: string,
  delta: number,
  printing: string = cardId,
  now = new Date().toISOString(),
): OwnedCard[] {
  if (!delta) return owned;
  const raw = owned.filter((o) => isPrinting(o, cardId, printing)).reduce((sum, o) => sum + o.quantity, 0);
  return setOwnedQuantity(owned, cardId, Math.max(0, raw + delta), printing, now);
}

/** Card ID -> total copies across printings. */
export function totalsByCard(owned: OwnedCard[]): Map<string, number> {
  const totals = new Map<string, number>();
  for (const o of owned) totals.set(o.cardId, (totals.get(o.cardId) ?? 0) + o.quantity);
  return totals;
}

/** Printing ID (the card ID for the standard art) -> copies, across the whole collection. */
export function totalsByPrinting(owned: OwnedCard[]): Map<string, number> {
  const totals = new Map<string, number>();
  for (const o of owned) {
    const p = printingOfEntry(o);
    totals.set(p, (totals.get(p) ?? 0) + o.quantity);
  }
  return totals;
}

/** Printing ID -> copies of one card, for printings that have any. */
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
}

/**
 * Card ID -> copies split into standard and alternate art (reprints count as
 * alternate art), with the total across both.
 */
export function printingSplits(owned: OwnedCard[]): Map<string, PrintingSplit> {
  const splits = new Map<string, PrintingSplit>();
  for (const o of owned) {
    const s = splits.get(o.cardId) ?? { standard: 0, alternate: 0, total: 0 };
    if (printingOfEntry(o) === o.cardId) s.standard += o.quantity;
    else s.alternate += o.quantity;
    s.total += o.quantity;
    splits.set(o.cardId, s);
  }
  return splits;
}

/** "Total 3 · 1 standard · 2 alt art". */
export function splitSummary(split: PrintingSplit): string {
  return `Total ${split.total} · ${split.standard} standard · ${split.alternate} alt art`;
}

export type CollectionSort = 'recent' | 'number' | 'name';

/** Which printings the Collection page lists. Reprints count as alternate art. */
export type PrintingFilter = 'all' | 'standard' | 'alternate';

export function matchesPrintingFilter(o: Pick<OwnedCard, 'cardId' | 'printing'>, filter: PrintingFilter): boolean {
  if (filter === 'all') return true;
  return (printingOfEntry(o) === o.cardId) === (filter === 'standard');
}

/** One Collection page row: the raw copies of one printing of a card, or one graded entry. */
export interface CollectionRow {
  card: Card;
  /** Printing ID; the card ID for the standard art. */
  printing: string;
  quantity: number;
  /** When the most recent of these copies was added. */
  dateAdded: string;
  /** Set on a graded entry's row. */
  grading?: Grading;
}

/**
 * The Collection page's rows: one per card and printing (copies added
 * together), for cards that match `query` and printings that match `filter`,
 * sorted by most recently added, card number (then printing) or name (then
 * number, printing). Same as `CollectionList` on iOS.
 */
export function collectionRows(
  owned: OwnedCard[],
  cardsById: Map<string, Card>,
  query: string,
  sort: CollectionSort,
  filter: PrintingFilter = 'all',
  /** Only cards of these rarities (the card's rarity); empty means all. */
  rarities: readonly string[] = [],
): CollectionRow[] {
  const rows = new Map<string, CollectionRow>();
  for (const o of owned) {
    if (o.quantity <= 0 || !matchesPrintingFilter(o, filter)) continue;
    const card = cardsById.get(o.cardId);
    if (!card || !matchesRarities(card, rarities) || !matchesQuery(card, query)) continue;
    const printing = printingOfEntry(o);
    const key = o.grading ? `${o.cardId}|${printing}|${gradingKey(o.grading)}` : `${o.cardId}|${printing}`;
    const row = rows.get(key);
    if (!row) rows.set(key, { card, printing, quantity: o.quantity, dateAdded: o.dateAdded, ...(o.grading ? { grading: o.grading } : {}) });
    else {
      row.quantity += o.quantity;
      if (o.dateAdded > row.dateAdded) row.dateAdded = o.dateAdded;
    }
  }
  // Raw copies before graded ones of the same printing.
  const byPrinting = (a: CollectionRow, b: CollectionRow) =>
    printingRank(a.printing) - printingRank(b.printing) || Number(!!a.grading) - Number(!!b.grading) || (b.grading?.grade ?? 0) - (a.grading?.grade ?? 0);
  return [...rows.values()].sort((a, b) => {
    if (sort === 'recent') return b.dateAdded.localeCompare(a.dateAdded);
    if (sort === 'name') return a.card.name.localeCompare(b.card.name) || a.card.id.localeCompare(b.card.id) || byPrinting(a, b);
    return a.card.id.localeCompare(b.card.id) || byPrinting(a, b);
  });
}
