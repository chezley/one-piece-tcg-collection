// Alternate-art printings of a card.
//
// The catalog folds every printing of a card into one entry: `id` is the
// standard art and `variants` lists the others in Bandai's numbering —
// `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
// reprints of the card in a later product (e.g. PRB-01). Decks reference the
// base card ID (deck rules count copies across all printings); the art a
// player picked is stored separately in `Deck.art`. Owned copies likewise keep
// the base card ID and record their printing in `OwnedCard.printing`.

import type { Card, Deck } from './types';

const SUFFIX = /_(p|r)(\d+)$/;

/** Sort key: standard art first, then parallels p1, p2…, then reprints r1, r2…. */
export function printingRank(printingId: string): number {
  const m = SUFFIX.exec(printingId);
  if (!m) return 0;
  return (m[1] === 'p' ? 1000 : 2000) + Number(m[2]);
}

/** Every printing of a card, standard art first, in Bandai's numbering order. */
export function printingsOf(card: Pick<Card, 'id' | 'variants'>): string[] {
  return [card.id, ...[...new Set(card.variants)].filter((v) => v !== card.id).sort((a, b) => printingRank(a) - printingRank(b))];
}

/** "Standard", "Parallel 2", "Reprint 1". */
export function printingLabel(printingId: string): string {
  const m = SUFFIX.exec(printingId);
  if (!m) return 'Standard';
  return `${m[1] === 'p' ? 'Parallel' : 'Reprint'} ${m[2]}`;
}

/** The base card ID of a printing ID (`OP01-001_p1` → `OP01-001`). */
export function baseIdOf(printingId: string): string {
  return printingId.replace(SUFFIX, '');
}

/** The printing a deck uses for a card: the one the player picked, else the standard art. */
export function chosenPrinting(deck: Pick<Deck, 'art'>, card: Pick<Card, 'id' | 'variants'>): string {
  const picked = deck.art?.[card.id];
  return picked && printingsOf(card).includes(picked) ? picked : card.id;
}

/**
 * Returns the deck's `art` map with `card` set to `printingId`. Picking the
 * standard art removes the entry, so the map only holds real choices.
 */
export function withArt(art: Deck['art'], cardId: string, printingId: string): Record<string, string> {
  const next = { ...(art ?? {}) };
  if (printingId === cardId) delete next[cardId];
  else next[cardId] = printingId;
  return next;
}
