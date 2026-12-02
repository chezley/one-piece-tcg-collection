// Card prices: per printing, the current minimum price on the marketplace
// picked in Settings (Quick buy).
//
// Built daily by tools/fetch_prices.py into
// OnePieceTCG/OnePieceTCG/Prices/prices.json, served at data/prices.json.
// Keyed by printing ID (`OP01-120`, `OP01-120_p2`, `OP01-120_r1`): every art
// has its own price.
// - TCGplayer (top level, US dollars): every printing; "Low" is the lowest
//   listing.
// - Cardmarket (`cardmarket`, euros): "Low", the lowest listing, of every art
//   matched to a Cardmarket product (standard arts and most alternate arts).
//   Other arts fall back to TCGplayer, labelled as such. Older files had
//   "Price" (Cardmarket's trend) instead.
// - Buy links (`links`): per printing, its Cardmarket product page and
//   TCGplayer product, for the card page's buy button (quickBuy.ts
//   `productUrl`). Built into their own file, Prices/links.json, served at
//   data/links.json and added to the prices with `withLinks`.
// Port: OnePieceTCG/OnePieceTCG/Catalog/Prices.swift — change them together
// (tests: prices.test.ts ↔ PricesTests.swift).

import type { Marketplace } from './quickBuy';

export interface PrintingPrice {
  /** Lowest price the printing is listed for. */
  low?: number;
  /** Cardmarket trend price, in files built before Cardmarket had `low`. */
  price?: number;
}

export interface PriceList {
  source: string;
  currency: string;
  prices: Record<string, PrintingPrice>;
}

/** Where one printing is sold. */
export interface PrintingLinks {
  /** Cardmarket product page after `/Products/Singles/`, e.g. "Adventure-on-Kamis-Island/Enel-OP15-118-V3". */
  cardmarket?: string;
  /** TCGplayer product ID. */
  tcgplayer?: number;
}

export interface PriceDataset extends PriceList {
  /** YYYY-MM-DD of the last refresh. */
  updated: string;
  /** Days a price is kept when its source stops listing it. */
  windowDays: number;
  /** Cardmarket prices; absent in older files. */
  cardmarket?: PriceList;
  /** Buy links per printing ID; absent in older files. */
  links?: Record<string, PrintingLinks>;
}

/** Prices/links.json: buy links per printing ID. */
export interface LinksFile {
  /** YYYY-MM-DD of the last refresh. */
  updated: string;
  links: Record<string, PrintingLinks>;
}

/** The prices with the buy links of `file` (kept as they are when it has none). */
export function withLinks(prices: PriceDataset, file: LinksFile | null | undefined): PriceDataset {
  return file && typeof file.links === 'object' && file.links ? { ...prices, links: file.links } : prices;
}

export const EMPTY_PRICES: PriceDataset = { source: '', currency: 'USD', updated: '', windowDays: 7, prices: {} };

const SYMBOLS: Record<string, string> = { USD: '$', EUR: '€', GBP: '£', JPY: '¥' };

/** "$1,234.50" (fixed format, so web and iOS print the same). */
export function formatPrice(value: number, currency: string): string {
  const [whole, cents] = Math.abs(value).toFixed(2).split('.');
  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  const symbol = SYMBOLS[currency];
  const amount = `${grouped}.${cents}`;
  return `${value < 0 ? '-' : ''}${symbol ?? ''}${amount}${symbol ? '' : ` ${currency}`}`;
}

/** The price of one printing in a list; null when there is none. */
export function priceOf(list: PriceList | undefined, printingId: string): PrintingPrice | null {
  const p = list?.prices[printingId];
  return p && (p.low !== undefined || p.price !== undefined) ? p : null;
}

function linesOf(p: PrintingPrice, currency: string): string[] {
  return [
    ...(p.low !== undefined ? [`Low ${formatPrice(p.low, currency)}`] : []),
    ...(p.price !== undefined ? [`Price ${formatPrice(p.price, currency)}`] : []),
  ];
}

/**
 * The lines shown under an art: ["Low $13.25"] on TCGplayer, ["Low €10.82"]
 * on Cardmarket. A printing
 * Cardmarket has no price for shows TCGplayer's, ending in "TCGplayer".
 */
export function priceLines(dataset: PriceDataset, printingId: string, market: Marketplace = 'tcgplayer'): string[] {
  const cm = market === 'cardmarket' ? priceOf(dataset.cardmarket, printingId) : null;
  if (cm && dataset.cardmarket) return linesOf(cm, dataset.cardmarket.currency);
  const p = priceOf(dataset, printingId);
  if (!p) return [];
  const lines = linesOf(p, dataset.currency);
  return market === 'cardmarket' ? [...lines, dataset.source || 'TCGplayer'] : lines;
}
