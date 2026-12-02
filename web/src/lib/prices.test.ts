import { describe, expect, it } from 'vitest';
import { formatPrice, priceLines, priceOf, withLinks, type PriceDataset } from './prices';
import { productUrl } from './quickBuy';

// Mirrored by OnePieceTCG/OnePieceTCGTests/PricesTests.swift.
const dataset: PriceDataset = {
  source: 'TCGplayer',
  currency: 'USD',
  updated: '2026-12-01',
  windowDays: 7,
  prices: {
    'EB01-006': { low: 13.25 },
    'EB01-006_p1': { low: 28 },
    'EB01-006_p2': { low: 1720.48 },
    'EB01-006_p3': {},
  },
  cardmarket: {
    source: 'Cardmarket',
    currency: 'EUR',
    prices: { 'EB01-006': { price: 10.82 }, 'OP01-001': { price: 2 }, 'EB01-006_p2': { low: 1499 } },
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
    expect(priceOf(dataset, 'EB01-006')).toEqual({ low: 13.25 });
    expect(priceOf(dataset, 'EB01-006_p3')).toBeNull();
    expect(priceOf(dataset, 'EB01-006_r1')).toBeNull();
    expect(priceOf(dataset.cardmarket, 'EB01-006')).toEqual({ price: 10.82 });
    expect(priceOf(undefined, 'EB01-006')).toBeNull();
  });
  it('lists only the TCGplayer lowest price', () => {
    expect(priceLines(dataset, 'EB01-006')).toEqual(['Low $13.25']);
    expect(priceLines(dataset, 'EB01-006', 'tcgplayer')).toEqual(['Low $13.25']);
    expect(priceLines(dataset, 'EB01-006_p1')).toEqual(['Low $28.00']);
    expect(priceLines(dataset, 'EB01-006_p2')).toEqual(['Low $1,720.48']);
    expect(priceLines(dataset, 'EB01-006_r1')).toEqual([]);
  });
  it('shows Cardmarket prices when Cardmarket is picked, else labelled TCGplayer ones', () => {
    expect(priceLines(dataset, 'EB01-006', 'cardmarket')).toEqual(['Price €10.82']);
    expect(priceLines(dataset, 'OP01-001', 'cardmarket')).toEqual(['Price €2.00']);
    expect(priceLines(dataset, 'EB01-006_p2', 'cardmarket')).toEqual(['Low €1,499.00']);
    expect(priceLines(dataset, 'EB01-006_p1', 'cardmarket')).toEqual(['Low $28.00', 'TCGplayer']);
    expect(priceLines(dataset, 'EB01-006_r1', 'cardmarket')).toEqual([]);
    expect(priceLines({ ...dataset, cardmarket: undefined }, 'EB01-006', 'cardmarket')).toEqual(['Low $13.25', 'TCGplayer']);
  });
  it('adds the buy links file to the prices', () => {
    const file = JSON.parse(
      '{"updated":"2026-12-02","links":{"OP15-118_p2":{"cardmarket":"Adventure-on-Kamis-Island/Enel-OP15-118-V3","tcgplayer":685479}}}',
    );
    const withFile = withLinks(dataset, file);
    expect(withFile.links?.['OP15-118_p2']).toEqual({ cardmarket: 'Adventure-on-Kamis-Island/Enel-OP15-118-V3', tcgplayer: 685479 });
    expect(productUrl('tcgplayer', 'OP15-118_p2', withFile.links)).toBe('https://www.tcgplayer.com/product/685479');
    expect(withFile.prices).toBe(dataset.prices);
    expect(withLinks(dataset, null)).toBe(dataset);
    expect(withLinks(dataset, { updated: '2026-12-02' } as never)).toBe(dataset);
    expect(dataset.links).toBeUndefined();
  });
});
