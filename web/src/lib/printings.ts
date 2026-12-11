// Alternate-art printings of a card.
//
// The catalog folds every printing of a card into one entry: `id` is the
// standard art and `variants` lists the others in Bandai's numbering —
// `OP01-001_p1`, `_p2`… are parallel / alternate arts, `_r1`, `_r2`… are
// reprints of the card in a later product (e.g. PRB-01). Decks reference the
// base card ID (deck rules count copies across all printings); the art a
// player picked is stored separately in `Deck.art` (and `Deck.artCopies` when
// a deck mixes arts of one card). Owned copies likewise keep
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

// ── Mixing arts ──────────────────────────────────────────────────────────
//
// A deck can play a card in several arts ("2× Standard, 1× TR, 1× SP").
// `Deck.art` holds the card's main art; `Deck.artCopies` holds, per printing
// ID, the copies played in another art. The main art takes whatever copies
// are left, so adding copies adds main-art copies, and removing copies takes
// them from the main art first, then from the last alt arts in printing order.

/** Copies of a card played in one printing. */
export interface ArtCopies {
  printing: string;
  copies: number;
}

type ArtChoice = Pick<Deck, 'art' | 'artCopies'>;

/**
 * How a deck's `count` copies of `card` split across its printings, in
 * printing order, leaving out printings with no copies.
 */
export function artSplit(deck: ArtChoice, card: Pick<Card, 'id' | 'variants'>, count: number): ArtCopies[] {
  const main = chosenPrinting(deck, card);
  const copies = new Map<string, number>();
  let left = Math.max(0, Math.floor(count));
  for (const p of printingsOf(card)) {
    if (p === main) continue;
    const n = Math.min(left, Math.max(0, Math.floor(deck.artCopies?.[p] ?? 0)));
    if (n > 0) copies.set(p, n);
    left -= n;
  }
  if (left > 0) copies.set(main, left);
  return printingsOf(card).flatMap((p) => (copies.has(p) ? [{ printing: p, copies: copies.get(p)! }] : []));
}

/** `artCopies` without any entry for `cardId`'s printings. */
export function withoutArtCopies(artCopies: Deck['artCopies'], cardId: string): Record<string, number> {
  return Object.fromEntries(Object.entries(artCopies ?? {}).filter(([p]) => baseIdOf(p) !== cardId));
}

/** Whether `printing` can take one more copy from the main art (+), or give one back (−). */
export function canStepArt(deck: ArtChoice, card: Pick<Card, 'id' | 'variants'>, count: number, printing: string, delta: 1 | -1): boolean {
  const main = chosenPrinting(deck, card);
  if (printing === main || !printingsOf(card).includes(printing)) return false;
  const split = artSplit(deck, card, count);
  const of = (p: string) => split.find((s) => s.printing === p)?.copies ?? 0;
  return delta > 0 ? of(main) > 0 : of(printing) > 0;
}

/**
 * `artCopies` after moving one copy of `card` from its main art to
 * `printing` (delta 1) or back (delta -1). Unchanged when that isn't
 * possible (see `canStepArt`). Rewrites the card's entries from what the deck
 * actually plays, so copies dropped by removing cards don't come back.
 */
export function steppedArtCopies(
  deck: ArtChoice,
  card: Pick<Card, 'id' | 'variants'>,
  count: number,
  printing: string,
  delta: 1 | -1,
): Record<string, number> {
  if (!canStepArt(deck, card, count, printing, delta)) return { ...(deck.artCopies ?? {}) };
  const main = chosenPrinting(deck, card);
  const next = withoutArtCopies(deck.artCopies, card.id);
  for (const { printing: p, copies } of artSplit(deck, card, count)) if (p !== main) next[p] = copies;
  const n = (next[printing] ?? 0) + delta;
  if (n > 0) next[printing] = n;
  else delete next[printing];
  return next;
}

/**
 * What the deck builder's art button says: null for all-standard, the art's
 * name when every copy uses one art ("SP"), else "2× Standard · 1× TR · 1× SP".
 */
export function artSummary(split: ArtCopies[], card: Printable): string | null {
  if (split.length === 0) return null;
  if (split.length === 1) return split[0].printing === card.id ? null : printingLabel(split[0].printing, card);
  return split.map((s) => `${s.copies}× ${printingLabel(s.printing, card)}`).join(' · ');
}
