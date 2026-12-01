// Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
//
// Neither marketplace lets a static website write to a user's account (their
// APIs need approved per-app credentials), so we use the import each site
// offers its own users:
//
// - Cardmarket: Wants → create a wants list → "Add deck list", which takes
//   one card per line: `1x Roronoa Zoro OP01-025 (V.2)`. The card number must
//   not be in brackets; `(V.n)` picks a version (V.1 = standard art, V.2… the
//   parallels in release order). Without a version Cardmarket takes any.
//   We copy the list to the clipboard and open the Wants page.
// - TCGplayer: Mass Entry, which can be pre-filled from the URL
//   (`c=` lines separated by `||`). From there the user adds the matches to
//   their cart or saves them to a list.
//
// The marketplace is chosen in Settings; the deck builder's Quick buy opens
// it straight away (`quickBuyUrl`).
//
// Change both formats together with their tests (quickBuy.test.ts).

import { printingLabel } from './printings';
import type { Card } from './types';

export type Marketplace = 'cardmarket' | 'tcgplayer';

export const MARKETPLACES: Record<Marketplace, { name: string; region: string }> = {
  cardmarket: { name: 'Cardmarket', region: 'Europe' },
  tcgplayer: { name: 'TCGplayer', region: 'North America' },
};

/** Marketplace Quick buy uses until the player picks one in Settings. */
export const DEFAULT_MARKETPLACE: Marketplace = 'cardmarket';

export const CARDMARKET_WANTS_URL = 'https://www.cardmarket.com/en/OnePiece/Wants';
export const TCGPLAYER_MASS_ENTRY_URL = 'https://www.tcgplayer.com/massentry';
const TCGPLAYER_PRODUCT_LINE = 'One Piece Card Game';

export interface BuyLine {
  card: Pick<Card, 'id' | 'name' | 'set' | 'variants'> & Partial<Pick<Card, 'variantRarities' | 'reprintSets'>>;
  /** The printing to buy: `card.id` (standard art) or one of `card.variants`. */
  printingId: string;
  quantity: number;
}

/**
 * Cardmarket version number for a printing, or null for "any version".
 * Standard art is V.1 and parallel N is V.(N+1). Reprints (`_rN`) are
 * products of a different Cardmarket expansion, so they can't be addressed
 * by version: they are requested as any version.
 */
export function cardmarketVersion(printingId: string): number | null {
  const m = /_(p|r)(\d+)$/.exec(printingId);
  if (!m) return 1;
  return m[1] === 'p' ? Number(m[2]) + 1 : null;
}

export function cardmarketLine({ card, printingId, quantity }: BuyLine): string {
  const version = cardmarketVersion(printingId);
  return `${quantity}x ${card.name} ${card.id}${version === null ? '' : ` (V.${version})`}`;
}

export function tcgplayerLine({ card, printingId, quantity }: BuyLine): string {
  // TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match.
  const parallel = /_p\d+$/.test(printingId) ? ' (Parallel)' : '';
  return `${quantity} ${card.name}${parallel} [${card.set}]`;
}

export function wantsListText(market: Marketplace, lines: BuyLine[]): string {
  return lines.map(market === 'cardmarket' ? cardmarketLine : tcgplayerLine).join('\n');
}

export function tcgplayerMassEntryUrl(lines: BuyLine[]): string {
  const params = new URLSearchParams({
    productline: TCGPLAYER_PRODUCT_LINE,
    c: lines.map(tcgplayerLine).join('||'),
  });
  return `${TCGPLAYER_MASS_ENTRY_URL}?${params.toString().replace(/\+/g, '%20')}`;
}

/**
 * The page Quick buy opens: TCGplayer Mass Entry pre-filled with the lines,
 * or the Cardmarket Wants page (the list goes on the clipboard).
 */
export function quickBuyUrl(market: Marketplace, lines: BuyLine[]): string {
  return market === 'tcgplayer' ? tcgplayerMassEntryUrl(lines) : CARDMARKET_WANTS_URL;
}

/** "SP", "SR Alt Art" etc. for display next to a line; null for the standard art. */
export function artNote(line: BuyLine): string | null {
  return line.printingId === line.card.id ? null : printingLabel(line.printingId, line.card);
}

/**
 * The lines to buy for a deck: the Leader plus every main-deck card in the
 * printing the player chose. With `owned`, copies already in the collection
 * are subtracted (any printing counts: the art doesn't change what a deck can
 * play) and cards that need nothing are dropped.
 */
export function buyLines(
  leader: BuyLine['card'] | null,
  cards: Array<{ card: BuyLine['card']; count: number }>,
  printingOf: (card: BuyLine['card']) => string,
  owned?: Map<string, number>,
): BuyLine[] {
  const wanted = [...(leader ? [{ card: leader, count: 1 }] : []), ...cards];
  return wanted.flatMap(({ card, count }) => {
    const quantity = count - (owned?.get(card.id) ?? 0);
    return quantity > 0 ? [{ card, printingId: printingOf(card), quantity }] : [];
  });
}
