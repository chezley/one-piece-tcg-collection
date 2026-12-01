// Card prices: per printing, the current price and the 7-day average on the
// marketplace picked in Settings (Quick buy).
//
// Built daily by tools/fetch_prices.py into
// OnePieceTCG/OnePieceTCG/Prices/prices.json, served at data/prices.json.
// Keyed by printing ID (`OP01-120`, `OP01-120_p2`, `OP01-120_r1`): every art
// has its own price.
// - TCGplayer (top level, US dollars): every printing; "Low" is the lowest
//   listing.
// - Cardmarket (`cardmarket`, euros): standard arts only, one price per day
//   ("Price"). Other arts fall back to TCGplayer, labelled as such.
// Port: OnePieceTCG/OnePieceTCG/Catalog/Prices.swift — change them together
// (tests: prices.test.ts ↔ PricesTests.swift).

import type { Marketplace } from './quickBuy';

export interface PrintingPrice {
  /** Lowest price the printing is listed for (TCGplayer). */
  low?: number;
  /** Latest price (Cardmarket, which has one per day). */
  price?: number;
  /** Average market price over the last `windowDays` days. */
  avg7?: number;
}

export interface PriceList {
  source: string;
  currency: string;
  prices: Record<string, PrintingPrice>;
}

export interface PriceDataset extends PriceList {
  /** YYYY-MM-DD of the last refresh. */
  updated: string;
  windowDays: number;
  /** Cardmarket prices of standard arts; absent in older files. */
  cardmarket?: PriceList;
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
  return p && (p.low !== undefined || p.price !== undefined || p.avg7 !== undefined) ? p : null;
}

function linesOf(p: PrintingPrice, currency: string, windowDays: number): string[] {
  return [
    ...(p.low !== undefined ? [`Low ${formatPrice(p.low, currency)}`] : []),
    ...(p.price !== undefined ? [`Price ${formatPrice(p.price, currency)}`] : []),
    ...(p.avg7 !== undefined ? [`${windowDays}d avg ${formatPrice(p.avg7, currency)}`] : []),
  ];
}

/**
 * The lines shown under an art: ["Low $13.25", "7d avg $22.10"] on
 * TCGplayer, ["Price €10.82", "7d avg €10.85"] on Cardmarket. A printing
 * Cardmarket has no price for shows TCGplayer's, ending in "TCGplayer".
 */
export function priceLines(dataset: PriceDataset, printingId: string, market: Marketplace = 'tcgplayer'): string[] {
  const cm = market === 'cardmarket' ? priceOf(dataset.cardmarket, printingId) : null;
  if (cm && dataset.cardmarket) return linesOf(cm, dataset.cardmarket.currency, dataset.windowDays);
  const p = priceOf(dataset, printingId);
  if (!p) return [];
  const lines = linesOf(p, dataset.currency, dataset.windowDays);
  return market === 'cardmarket' ? [...lines, dataset.source || 'TCGplayer'] : lines;
}
