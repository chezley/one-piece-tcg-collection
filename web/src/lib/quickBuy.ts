// Quick buy: turn a deck into a wants list on Cardmarket or TCGplayer.
//
// Neither marketplace lets a static website write to a user's account (their
// APIs need approved per-app credentials), so we use the import each site
// offers its own users:
//
// - Cardmarket: Wants → create a wants list → "Add deck list", which takes
//   one card per line: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`.
//   The card number must not be in brackets. The version only sticks when
//   the expansion follows it (tested 2026-12: without it the import drops
//   the version and takes any art). Versions are numbered per Cardmarket
//   expansion, so both come from the art's own product link
//   (`Legacy-of-the-Master/Sanji-OP12-070-V2`, see `cardmarketProduct`).
//   Without a link we fall back to V.1 = standard art, V.2… the parallels
//   in release order, with no expansion (which Cardmarket may ignore).
//   We copy the list to the clipboard and open the Wants page.
// - TCGplayer: Mass Entry, which can be pre-filled from the URL
//   (`c=` lines separated by `||`). From there the user adds the matches to
//   their cart or saves them to a list.
//
// The marketplace is chosen in Settings; the deck builder's Quick buy opens
// it straight away (`quickBuyUrl`). A card page's buy button opens the art's
// own product page there (`productUrl`).
//
// Change both formats together with their tests (quickBuy.test.ts).

import type { PrintingLinks } from './prices';
import { baseIdOf, printingLabel, type ArtCopies } from './printings';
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
const CARDMARKET_PRODUCTS_URL = 'https://www.cardmarket.com/en/OnePiece/Products';
const TCGPLAYER_URL = 'https://www.tcgplayer.com';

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

/**
 * Expansion and version of a printing's Cardmarket product, read from its
 * product link (`Legacy-of-the-Master/Sanji-OP12-070-V2` →
 * "Legacy of the Master", 2; no `-Vn` → 1). Null without a usable link.
 */
export function cardmarketProduct(link?: PrintingLinks): { expansion: string; version: number } | null {
  const m = /^([^/]+)\/[^/]*?(?:-V(\d+))?$/.exec(link?.cardmarket ?? '');
  if (!m) return null;
  return { expansion: CARDMARKET_EXPANSION_NAMES[m[1]] ?? m[1].replace(/-/g, ' '), version: m[2] ? Number(m[2]) : 1 };
}

/**
 * Cardmarket expansions whose name the link slug loses punctuation from. The
 * import matches the name exactly (tested 2026-12: "Adventure on Kamis
 * Island" fails, and Cardmarket writes "Kami’s" with a curly apostrophe), so these are spelled out. Same table on iOS and Android.
 */
export const CARDMARKET_EXPANSION_NAMES: Record<string, string> = {
  'Adventure-on-Kamis-Island': "Adventure on Kami’s Island",
  'The-Azure-Seas-Seven': "The Azure Sea’s Seven",
};

/**
 * One wants-list line. With the art's product link (`links`, by printing ID)
 * it names Cardmarket's own version and expansion, which the import needs
 * to keep the version: `1x Sanji OP12-070 (V.2) (Legacy of the Master)`.
 */
export function cardmarketLine({ card, printingId, quantity }: BuyLine, links?: Record<string, PrintingLinks>): string {
  const product = cardmarketProduct(links?.[printingId]);
  if (product) return `${quantity}x ${card.name} ${card.id} (V.${product.version}) (${product.expansion})`;
  const version = cardmarketVersion(printingId);
  return `${quantity}x ${card.name} ${card.id}${version === null ? '' : ` (V.${version})`}`;
}

export function tcgplayerLine({ card, printingId, quantity }: BuyLine): string {
  // TCGplayer names alternate arts "<name> (Parallel)"; the set code narrows the match.
  const parallel = /_p\d+$/.test(printingId) ? ' (Parallel)' : '';
  return `${quantity} ${card.name}${parallel} [${card.set}]`;
}

export function wantsListText(market: Marketplace, lines: BuyLine[], links?: Record<string, PrintingLinks>): string {
  return lines.map((l) => (market === 'cardmarket' ? cardmarketLine(l, links) : tcgplayerLine(l))).join('\n');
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

/**
 * The page to buy one printing on: its own product page when the price
 * data links it (`links`, from tools/fetch_prices.py), else a search for the
 * card number, which lists every art.
 */
export function productUrl(market: Marketplace, printingId: string, links?: Record<string, PrintingLinks>): string {
  const link = links?.[printingId];
  const cardId = encodeURIComponent(baseIdOf(printingId));
  if (market === 'cardmarket') {
    return link?.cardmarket
      ? `${CARDMARKET_PRODUCTS_URL}/Singles/${link.cardmarket.split('/').map(encodeURIComponent).join('/')}`
      : `${CARDMARKET_PRODUCTS_URL}/Search?searchString=${cardId}`;
  }
  return link?.tcgplayer
    ? `${TCGPLAYER_URL}/product/${link.tcgplayer}`
    : `${TCGPLAYER_URL}/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=${cardId}`;
}

/** "SP", "SR Alt Art" etc. for display next to a line; null for the standard art. */
export function artNote(line: BuyLine): string | null {
  return line.printingId === line.card.id ? null : printingLabel(line.printingId, line.card);
}

/**
 * The lines to buy for a deck: the Leader plus every main-deck card, one line
 * per art the deck plays it in (`splitOf`, e.g. `artSplit`). With `owned`
 * (printing ID -> copies, the standard art under the card ID), copies already
 * in the collection are subtracted: first those of the same art, then any
 * other printing (the art doesn't change what a deck can play) from the first
 * line on. Lines that need nothing are dropped.
 */
export function buyLines(
  leader: BuyLine['card'] | null,
  cards: Array<{ card: BuyLine['card']; count: number }>,
  splitOf: (card: BuyLine['card'], count: number) => ArtCopies[],
  owned?: Map<string, number>,
): BuyLine[] {
  const wanted = [...(leader ? [{ card: leader, count: 1 }] : []), ...cards];
  return wanted.flatMap(({ card, count }) => {
    const split = splitOf(card, count);
    if (!owned) return split.map(({ printing, copies }) => ({ card, printingId: printing, quantity: copies }));
    const exact = (p: string) => owned.get(p) ?? 0;
    let total = 0;
    for (const [p, n] of owned) if (baseIdOf(p) === card.id) total += n;
    let spare = total - split.reduce((s, { printing, copies }) => s + Math.min(copies, exact(printing)), 0);
    return split.flatMap(({ printing, copies }) => {
      let quantity = copies - Math.min(copies, exact(printing));
      const covered = Math.min(quantity, Math.max(0, spare));
      quantity -= covered;
      spare -= covered;
      return quantity > 0 ? [{ card, printingId: printing, quantity }] : [];
    });
  });
}
