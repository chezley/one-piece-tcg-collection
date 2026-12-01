// Alternate-art printings of a card.
//
// The catalog folds every printing of a card into one entry: `id` is the
// standard art and `variants` lists the others in Bandai's numbering —
// `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
// reprints of the card in a later product (e.g. PRB-01). Decks reference the
// base card ID (deck rules count copies across all printings); the art a
// player picked is stored separately in `Deck.art`. Owned copies likewise keep
// the base card ID and record their printing in `OwnedCard.printing`.
//
// Alt arts are named by their rarity (`Card.variantRarities`, from
// tools/fetch_catalog.py): "SP", "TR", "STP", "UP", "Manga Rare"… or "SR Alt Art" for a
// plain parallel of the card's own rarity. Reprints are named after the
// product they were reprinted in (`Card.reprintSets`): "PRB-01 Reprint". Port: OnePieceTCG/OnePieceTCG/
// DeckBuilding/Printings.swift — change them together.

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

/**
 * Alt-art rarities that aren't a plain parallel of the card's own rarity,
 * with their full names. Any other code (SR, SEC, L…) is a parallel.
 */
export const ALT_ART_RARITIES: Record<string, string> = {
  SP: 'Special Rare',
  TR: 'Treasure Rare',
  JDG: 'Judge Promo',
  STP: 'Store Tournament Promo',
  PRE: 'Pre-Release Promo',
  CS: 'Championship Promo',
  UP: 'Unnumbered Promo',
  MR: 'Manga Rare',
};

/** Rarities shown by their full name rather than their code. */
const SPELLED_OUT = new Set(['MR']);

type Printable = Pick<Card, 'id' | 'variants'> & Partial<Pick<Card, 'variantRarities' | 'reprintSets'>>;

/**
 * "SP", "Manga Rare" or "SR Alt Art" by rarity; a reprint without a special
 * rarity is named after its product, "PRB-01 Reprint". Null when the catalog
 * knows neither.
 */
function printingName(card: Printable | undefined, printingId: string): string | null {
  const code = card?.variantRarities?.[printingId];
  if (code) {
    if (SPELLED_OUT.has(code)) return ALT_ART_RARITIES[code];
    return code in ALT_ART_RARITIES ? code : `${code} Alt Art`;
  }
  const product = /_r\d+$/.test(printingId) ? card?.reprintSets?.[printingId] : undefined;
  return product ? `${product} Reprint` : null;
}

/**
 * "Standard", "SP", "STP 2", "Manga Rare", "SR Alt Art", "PRB-01 Reprint".
 * Alt arts (and manga reprints) are named by their rarity, other reprints by
 * the product they were reprinted in; numbered when a card has several of one
 * name ("UP", "UP 2"…, in printing order). Without either: "Parallel 2" /
 * "Reprint 1".
 */
export function printingLabel(printingId: string, card?: Printable): string {
  const m = SUFFIX.exec(printingId);
  if (!m) return 'Standard';
  const name = printingName(card, printingId);
  if (!name || !card) return `${m[1] === 'p' ? 'Parallel' : 'Reprint'} ${m[2]}`;
  const same = printingsOf(card).filter((p) => printingName(card, p) === name);
  const n = same.indexOf(printingId) + 1;
  return n > 1 ? `${name} ${n}` : name;
}

/** "Special Rare (SP)" for promo / special rarities, else the short label. */
export function printingTitle(printingId: string, card?: Printable): string {
  const code = card?.variantRarities?.[printingId];
  const label = printingLabel(printingId, card);
  if (!code || !(code in ALT_ART_RARITIES) || SPELLED_OUT.has(code)) return label;
  return `${ALT_ART_RARITIES[code]} (${label})`;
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
