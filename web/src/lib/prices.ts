// Card prices: the lowest listing and the 7-day average of each printing.
//
// Built daily by tools/fetch_prices.py from TCGplayer prices (via the OPTCG
// API) into OnePieceTCG/OnePieceTCG/Prices/prices.json, served at
// data/prices.json. Keyed by printing ID (`OP01-120`, `OP01-120_p2`,
// `OP01-120_r1`): every art has its own price. Port:
// OnePieceTCG/OnePieceTCG/Catalog/Prices.swift — change them together
// (tests: prices.test.ts ↔ PricesTests.swift).

export interface PrintingPrice {
  /** Lowest price the printing is listed for. */
  low?: number;
  /** Average market price over the last `windowDays` days. */
  avg7?: number;
}

export interface PriceDataset {
  source: string;
  currency: string;
  /** YYYY-MM-DD of the last refresh. */
  updated: string;
  windowDays: number;
  prices: Record<string, PrintingPrice>;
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

/** The price of one printing; null when there is none. */
export function priceOf(dataset: PriceDataset, printingId: string): PrintingPrice | null {
  const p = dataset.prices[printingId];
  return p && (p.low !== undefined || p.avg7 !== undefined) ? p : null;
}

/** ["Low $13.25", "7d avg $22.10"]: the lines shown under a card number. */
export function priceLines(dataset: PriceDataset, printingId: string): string[] {
  const p = priceOf(dataset, printingId);
  if (!p) return [];
  return [
    ...(p.low !== undefined ? [`Low ${formatPrice(p.low, dataset.currency)}`] : []),
    ...(p.avg7 !== undefined ? [`${dataset.windowDays}d avg ${formatPrice(p.avg7, dataset.currency)}`] : []),
  ];
}
