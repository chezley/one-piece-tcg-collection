import { describe, expect, it } from 'vitest';
import {
  centsOnDay,
  collectionValueHistory,
  dayNumber,
  formatPercent,
  isoDate,
  movers,
  printingHistory,
  type PriceHistoryFile,
} from './priceHistory';

// Mirrored by OnePieceTCG/OnePieceTCGTests/PriceHistoryTests.swift.
// Day 0 is 2026-11-30, the last day 2026-12-09 (day 9).
const file: PriceHistoryFile = {
  updated: '2026-12-09',
  start: '2026-11-30',
  tcgplayer: {
    currency: 'USD',
    prices: {
      A: [0, 1000, 3, 1200, 8, 1500],
      B: [0, 200, 5, 100],
      C: [2, 50, 6, 0],
      D: [0, 300],
    },
  },
  cardmarket: {
    currency: 'EUR',
    prices: {
      A: [1, 900, 9, 800],
    },
  },
};

const owned = (entries: [string, number][]) => new Map(entries);

describe('price history', () => {
  it('converts dates to day numbers and back', () => {
    expect(dayNumber('1970-01-01')).toBe(0);
    expect(dayNumber('2026-11-30')).toBe(20787);
    expect(dayNumber('2024-03-01') - dayNumber('2024-02-28')).toBe(2);
    expect(isoDate(20787)).toBe('2026-11-30');
    expect(isoDate(dayNumber('2027-01-01') - 1)).toBe('2026-12-31');
    expect(isoDate(dayNumber('2000-02-29'))).toBe('2000-02-29');
  });

  it('reads the price on a day: it holds until the next point, 0 means none', () => {
    const a = file.tcgplayer!.prices.A;
    expect(centsOnDay(a, 0)).toBe(1000);
    expect(centsOnDay(a, 2)).toBe(1000);
    expect(centsOnDay(a, 3)).toBe(1200);
    expect(centsOnDay(a, 9)).toBe(1500);
    const c = file.tcgplayer!.prices.C;
    expect(centsOnDay(c, 1)).toBeNull();
    expect(centsOnDay(c, 2)).toBe(50);
    expect(centsOnDay(c, 6)).toBeNull();
    expect(centsOnDay(undefined, 3)).toBeNull();
  });

  it('charts one printing over a range, ending on the last day', () => {
    const h = printingHistory(file, 'A', 'tcgplayer', 7)!;
    expect(h.currency).toBe('USD');
    expect(h.market).toBe('tcgplayer');
    expect(h.points.map((p) => p.date)).toEqual([
      '2026-12-03', '2026-12-04', '2026-12-05', '2026-12-06', '2026-12-07', '2026-12-08', '2026-12-09',
    ]);
    expect(h.points.map((p) => p.value)).toEqual([12, 12, 12, 12, 12, 15, 15]);
    // A range longer than the history starts at its first day.
    expect(printingHistory(file, 'A', 'tcgplayer', 365)!.points).toHaveLength(10);
    // Days without a price are null.
    expect(printingHistory(file, 'C', 'tcgplayer', 365)!.points.map((p) => p.value)).toEqual([
      null, null, 0.5, 0.5, 0.5, 0.5, null, null, null, null,
    ]);
    expect(printingHistory(file, 'C', 'tcgplayer', 3)).toBeNull();
    expect(printingHistory(file, 'Z', 'tcgplayer', 30)).toBeNull();
  });

  it('uses Cardmarket from its own first day, falling back to TCGplayer', () => {
    const cm = printingHistory(file, 'A', 'cardmarket', 365)!;
    expect(cm.currency).toBe('EUR');
    expect(cm.market).toBe('cardmarket');
    expect(cm.points[0]).toEqual({ date: '2026-12-01', value: 9 });
    expect(cm.points.at(-1)).toEqual({ date: '2026-12-09', value: 8 });
    const fallback = printingHistory(file, 'B', 'cardmarket', 7)!;
    expect(fallback.market).toBe('tcgplayer');
    expect(fallback.currency).toBe('USD');
  });

  it('sums the collection value per day', () => {
    const v = collectionValueHistory(file, owned([['A', 2], ['B', 3], ['C', 1], ['X', 4], ['D', 0]]), 'tcgplayer', 7)!;
    expect(v.currency).toBe('USD');
    // Days 3..9: A 12/12/12/12/12/15/15 ×2, B 2/2/1/1/1/1/1 ×3, C 0.5 on days 3–5.
    expect(v.points.map((p) => p.value)).toEqual([30.5, 30.5, 27.5, 27, 27, 33, 33]);
    expect(v.points[0].date).toBe('2026-12-03');
    // C (no price now) and X (never priced): 5 copies not counted.
    expect(v.unpriced).toBe(5);
  });

  it('counts a printing at its first price before its history starts', () => {
    const late: PriceHistoryFile = {
      updated: '2026-12-05',
      start: '2026-11-30',
      tcgplayer: { currency: 'USD', prices: { A: [0, 100], E: [3, 400, 4, 500] } },
    };
    const v = collectionValueHistory(late, owned([['A', 1], ['E', 1]]), 'tcgplayer', 365)!;
    expect(v.points.map((p) => p.value)).toEqual([5, 5, 5, 5, 6, 6]);
    // The printing's own chart still starts on its first day.
    expect(printingHistory(late, 'E', 'tcgplayer', 365)!.points.map((p) => p.value)).toEqual([null, null, null, 4, 5, 5]);
  });

  it('never mixes currencies: Cardmarket counts only Cardmarket prices', () => {
    const v = collectionValueHistory(file, owned([['A', 1], ['B', 1]]), 'cardmarket', 30)!;
    expect(v.currency).toBe('EUR');
    expect(v.points).toHaveLength(9);
    expect(v.points.map((p) => p.value)).toEqual([9, 9, 9, 9, 9, 9, 9, 9, 8]);
    expect(v.unpriced).toBe(1);
  });

  it('has no chart without history', () => {
    expect(collectionValueHistory({ updated: '', start: '' }, owned([['A', 1]]), 'tcgplayer', 7)).toBeNull();
    expect(collectionValueHistory({ ...file, cardmarket: undefined }, owned([['A', 1]]), 'cardmarket', 7)).toBeNull();
    expect(printingHistory({ updated: '', start: '' }, 'A', 'tcgplayer', 7)).toBeNull();
  });

  it('finds the week’s biggest risers and fallers among owned cards', () => {
    const m = movers(file, owned([['A', 2], ['B', 3], ['C', 1], ['D', 1], ['X', 1]]), 'tcgplayer')!;
    // Week: day 2 → day 9.
    expect(m.currency).toBe('USD');
    expect(m.risers).toEqual([{ printing: 'A', copies: 2, from: 10, to: 15, change: 5, percent: 50 }]);
    expect(m.fallers).toEqual([{ printing: 'B', copies: 3, from: 2, to: 1, change: -1, percent: -50 }]);
    // Ranked by change per copy, then by percentage; limited.
    const tied: PriceHistoryFile = {
      updated: '2026-12-07',
      start: '2026-11-30',
      tcgplayer: { currency: 'USD', prices: { P: [0, 100, 7, 200], Q: [0, 1000, 7, 1100], R: [0, 300, 7, 600], S: [0, 50, 7, 150] } },
    };
    const ranked = movers(tied, owned([['P', 1], ['Q', 1], ['R', 1], ['S', 1]]), 'tcgplayer', 7, 3)!;
    expect(ranked.risers.map((r) => r.printing)).toEqual(['R', 'S', 'P']);
    expect(ranked.fallers).toEqual([]);
  });

  it('formats percentages', () => {
    expect(formatPercent(50)).toBe('+50%');
    expect(formatPercent(-2.5)).toBe('-3%');
    expect(formatPercent(2.5)).toBe('+3%');
    expect(formatPercent(0.4)).toBe('0%');
    expect(formatPercent(-0.4)).toBe('0%');
  });
});
