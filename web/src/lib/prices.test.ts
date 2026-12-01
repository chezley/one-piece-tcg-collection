import { describe, expect, it } from 'vitest';
import { formatPrice, priceLines, priceOf, type PriceDataset } from './prices';

// Mirrored by OnePieceTCG/OnePieceTCGTests/PricesTests.swift.
const dataset: PriceDataset = {
  source: 'TCGplayer',
  currency: 'USD',
  updated: '2026-12-01',
  windowDays: 7,
  prices: {
    'EB01-006': { low: 13.25, avg7: 22.1 },
    'EB01-006_p1': { low: 28 },
    'EB01-006_p2': { avg7: 1720.48 },
    'EB01-006_p3': {},
  },
  cardmarket: {
    source: 'Cardmarket',
    currency: 'EUR',
    prices: { 'EB01-006': { price: 10.82, avg7: 10.85 }, 'OP01-001': { price: 2 } },
  },
};

describe('prices', () => {
  it('formats amounts with two decimals and thousands separators', () => {
    expect(formatPrice(13.25, 'USD')).toBe('$13.25');
    expect(formatPrice(0.1, 'USD')).toBe('$0.10');
    expect(formatPrice(1234567.891, 'USD')).toBe('$1,234,567.89');
    expect(formatPrice(5, 'EUR')).toBe('€5.00');
    expect(formatPrice(5, 'CHF')).toBe('5.00 CHF');
  });
  it('looks prices up per printing', () => {
    expect(priceOf(dataset, 'EB01-006')).toEqual({ low: 13.25, avg7: 22.1 });
    expect(priceOf(dataset, 'EB01-006_p3')).toBeNull();
    expect(priceOf(dataset, 'EB01-006_r1')).toBeNull();
    expect(priceOf(dataset.cardmarket, 'EB01-006')).toEqual({ price: 10.82, avg7: 10.85 });
    expect(priceOf(undefined, 'EB01-006')).toBeNull();
  });
  it('lists the TCGplayer lowest price and 7-day average', () => {
    expect(priceLines(dataset, 'EB01-006')).toEqual(['Low $13.25', '7d avg $22.10']);
    expect(priceLines(dataset, 'EB01-006', 'tcgplayer')).toEqual(['Low $13.25', '7d avg $22.10']);
    expect(priceLines(dataset, 'EB01-006_p1')).toEqual(['Low $28.00']);
    expect(priceLines(dataset, 'EB01-006_p2')).toEqual(['7d avg $1,720.48']);
    expect(priceLines(dataset, 'EB01-006_r1')).toEqual([]);
  });
  it('shows Cardmarket prices when Cardmarket is picked, else labelled TCGplayer ones', () => {
    expect(priceLines(dataset, 'EB01-006', 'cardmarket')).toEqual(['Price €10.82', '7d avg €10.85']);
    expect(priceLines(dataset, 'OP01-001', 'cardmarket')).toEqual(['Price €2.00']);
    expect(priceLines(dataset, 'EB01-006_p1', 'cardmarket')).toEqual(['Low $28.00', 'TCGplayer']);
    expect(priceLines(dataset, 'EB01-006_r1', 'cardmarket')).toEqual([]);
    expect(priceLines({ ...dataset, cardmarket: undefined }, 'EB01-006', 'cardmarket')).toEqual(['Low $13.25', '7d avg $22.10', 'TCGplayer']);
  });
});
