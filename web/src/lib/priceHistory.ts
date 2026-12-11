// Price history: a year of daily prices per printing, for the Stats page's
// collection value chart and movers and the card page's price chart.
//
// Built by tools/fetch_prices.py into
// OnePieceTCG/OnePieceTCG/Prices/price-history.json, served at
// data/price-history.json. To stay small it keeps, per printing and
// marketplace, only the days the price moved (by 3% and 5 cents at least): a
// flat list [day, cents, day, cents, ...], `day` counting from the file's
// `start`. A price holds until the next point; 0 cents means the printing had
// no price from that day on. Prices are each day's lowest listing, the price
// the app shows. History starts when the pipeline started recording
// (2026-11-30).
//
// Port: OnePieceTCG/OnePieceTCG/Prices/PriceHistory.swift — change them
// together (tests: priceHistory.test.ts ↔ PriceHistoryTests.swift).

import type { Marketplace } from './quickBuy';

export interface MarketHistory {
  currency: string;
  /** Printing ID → [day, cents, day, cents, ...]. */
  prices: Record<string, number[]>;
}

export interface PriceHistoryFile {
  /** YYYY-MM-DD of the last recorded day. */
  updated: string;
  /** YYYY-MM-DD of day 0. */
  start: string;
  tcgplayer?: MarketHistory;
  cardmarket?: MarketHistory;
}

export const EMPTY_PRICE_HISTORY: PriceHistoryFile = { updated: '', start: '' };

export interface HistoryRange {
  id: '7d' | '30d' | '90d' | '1y';
  label: string;
  days: number;
}

export const HISTORY_RANGES: readonly HistoryRange[] = [
  { id: '7d', label: '7d', days: 7 },
  { id: '30d', label: '30d', days: 30 },
  { id: '90d', label: '90d', days: 90 },
  { id: '1y', label: '1y', days: 365 },
];

/** Days since 1970-01-01 of a YYYY-MM-DD date (proleptic Gregorian, no time zones). */
export function dayNumber(iso: string): number {
  const [y0, m, d] = iso.split('-').map(Number);
  const y = m <= 2 ? y0 - 1 : y0;
  const era = Math.floor(y / 400);
  const yoe = y - era * 400;
  const doy = Math.floor((153 * (m + (m > 2 ? -3 : 9)) + 2) / 5) + d - 1;
  const doe = yoe * 365 + Math.floor(yoe / 4) - Math.floor(yoe / 100) + doy;
  return era * 146097 + doe - 719468;
}

/** The YYYY-MM-DD date of a day number (inverse of `dayNumber`). */
export function isoDate(day: number): string {
  const z = day + 719468;
  const era = Math.floor(z / 146097);
  const doe = z - era * 146097;
  const yoe = Math.floor((doe - Math.floor(doe / 1460) + Math.floor(doe / 36524) - Math.floor(doe / 146096)) / 365);
  const doy = doe - (365 * yoe + Math.floor(yoe / 4) - Math.floor(yoe / 100));
  const mp = Math.floor((5 * doy + 2) / 153);
  const d = doy - Math.floor((153 * mp + 2) / 5) + 1;
  const m = mp < 10 ? mp + 3 : mp - 9;
  const y = yoe + era * 400 + (m <= 2 ? 1 : 0);
  return `${String(y).padStart(4, '0')}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

/** Price in cents on `day` (counted from the file's start); null when it had none. */
export function centsOnDay(series: readonly number[] | undefined, day: number): number | null {
  if (!series) return null;
  let cents = 0;
  for (let i = 0; i + 1 < series.length && series[i] <= day; i += 2) cents = series[i + 1];
  return cents > 0 ? cents : null;
}

/** First day (from the file's start) any printing of the marketplace has a price; null when none. */
function firstDay(market: MarketHistory | undefined): number | null {
  let first: number | null = null;
  for (const series of Object.values(market?.prices ?? {})) {
    if (series.length >= 2 && (first === null || series[0] < first)) first = series[0];
  }
  return first;
}

function marketOf(file: PriceHistoryFile, market: Marketplace): MarketHistory | undefined {
  return market === 'cardmarket' ? file.cardmarket : file.tcgplayer;
}

/** The days a chart of the last `days` days shows: from..to, counted from the file's start; null without data. */
function window(file: PriceHistoryFile, market: MarketHistory | undefined, days: number): { from: number; to: number } | null {
  if (!file.updated || !file.start) return null;
  const first = firstDay(market);
  if (first === null) return null;
  const to = dayNumber(file.updated) - dayNumber(file.start);
  const from = Math.max(first, to - days + 1);
  return from <= to ? { from, to } : null;
}

export interface PricePoint {
  /** YYYY-MM-DD. */
  date: string;
  /** Price (currency units); null on days it had none. */
  value: number | null;
}

export interface PrintingHistory {
  currency: string;
  /** Marketplace the prices are from (Cardmarket falls back to TCGplayer). */
  market: Marketplace;
  points: PricePoint[];
}

/**
 * Daily prices of one printing over the last `days` days on `market`. A
 * printing Cardmarket has no history for falls back to TCGplayer's, like
 * the price lines. Null when it has no price in the range.
 */
export function printingHistory(file: PriceHistoryFile, printingId: string, market: Marketplace, days: number): PrintingHistory | null {
  const order: Marketplace[] = market === 'cardmarket' ? ['cardmarket', 'tcgplayer'] : ['tcgplayer'];
  for (const m of order) {
    const list = marketOf(file, m);
    const series = list?.prices[printingId];
    const range = window(file, list, days);
    if (!list || !series || !range) continue;
    const points: PricePoint[] = [];
    for (let day = range.from; day <= range.to; day++) {
      const cents = centsOnDay(series, day);
      points.push({ date: isoDate(dayNumber(file.start) + day), value: cents === null ? null : cents / 100 });
    }
    if (points.some((p) => p.value !== null)) return { currency: list.currency, market: m, points };
  }
  return null;
}

export interface ValuePoint {
  date: string;
  /** Collection value that day (currency units). */
  value: number;
}

export interface ValueHistory {
  currency: string;
  points: ValuePoint[];
  /** Owned copies with no price on the last day (not counted). */
  unpriced: number;
}

/**
 * The collection's value each day over the last `days` days: copies × that
 * day's price per printing, on `market` only (no fallback, so currencies
 * never mix). Before a printing's first recorded price it counts at that
 * first price, so the value only moves when prices do, not when a printing
 * starts being tracked. Null when the marketplace has no history.
 */
export function collectionValueHistory(
  file: PriceHistoryFile,
  ownedByPrinting: ReadonlyMap<string, number>,
  market: Marketplace,
  days: number,
): ValueHistory | null {
  const list = marketOf(file, market);
  const range = window(file, list, days);
  if (!list || !range) return null;
  const totals = new Array<number>(range.to - range.from + 1).fill(0);
  let unpriced = 0;
  for (const [printing, copies] of ownedByPrinting) {
    if (copies <= 0) continue;
    const series = list.prices[printing];
    const first = series && series.length >= 2 ? series : null;
    for (let day = range.from; day <= range.to; day++) {
      const cents = first && day < first[0] ? first[1] : centsOnDay(series, day);
      totals[day - range.from] += (cents ?? 0) * copies;
    }
    if (centsOnDay(series, range.to) === null) unpriced += copies;
  }
  const start = dayNumber(file.start);
  return {
    currency: list.currency,
    points: totals.map((cents, i) => ({ date: isoDate(start + range.from + i), value: cents / 100 })),
    unpriced,
  };
}

export interface Mover {
  printing: string;
  copies: number;
  /** Price per copy at the start and end of the period. */
  from: number;
  to: number;
  /** to − from, per copy. */
  change: number;
  /** Change in percent of `from`. */
  percent: number;
}

export interface Movers {
  currency: string;
  /** Biggest rises per copy first. */
  risers: Mover[];
  /** Biggest falls per copy first. */
  fallers: Mover[];
}

/**
 * The owned printings whose price moved most over the last `days` days
 * (default a week) on `market`: up to `limit` risers and fallers, by the
 * change per copy (ties: bigger percentage, then printing ID). Printings
 * without a price at either end are left out. Null without history.
 */
export function movers(
  file: PriceHistoryFile,
  ownedByPrinting: ReadonlyMap<string, number>,
  market: Marketplace,
  days = 7,
  limit = 5,
): Movers | null {
  const list = marketOf(file, market);
  const range = window(file, list, days + 1);
  if (!list || !range) return null;
  const all: Mover[] = [];
  for (const [printing, copies] of ownedByPrinting) {
    if (copies <= 0) continue;
    const series = list.prices[printing];
    const from = centsOnDay(series, range.from);
    const to = centsOnDay(series, range.to);
    if (from === null || to === null || from === to) continue;
    all.push({ printing, copies, from: from / 100, to: to / 100, change: (to - from) / 100, percent: ((to - from) / from) * 100 });
  }
  const byMove = (a: Mover, b: Mover) =>
    Math.abs(b.change) - Math.abs(a.change) || Math.abs(b.percent) - Math.abs(a.percent) || (a.printing < b.printing ? -1 : a.printing > b.printing ? 1 : 0);
  return {
    currency: list.currency,
    risers: all.filter((m) => m.change > 0).sort(byMove).slice(0, limit),
    fallers: all.filter((m) => m.change < 0).sort(byMove).slice(0, limit),
  };
}

/** "+12%", "-3%", "0%" (rounded half away from zero, the same on web and iOS). */
export function formatPercent(percent: number): string {
  const rounded = Math.round(Math.abs(percent));
  if (rounded === 0) return '0%';
  return `${percent < 0 ? '-' : '+'}${rounded}%`;
}
