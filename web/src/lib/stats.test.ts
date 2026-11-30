import { describe, expect, it } from 'vitest';
import { collectionStats } from './stats';
import type { Card } from './types';

// Same cases as OnePieceTCGTests/CollectionStatsTests.swift.
const card = (id: string, set: string, rarity: string, category: string, colors: string[]): Card => ({
  id, name: id, set, rarity, category, colors, cost: null, life: null, power: null, counter: null, attribute: null,
  traits: [], effect: null, trigger: null, image: null, variants: [], products: [],
});

const cards = [
  card('OP01-001', 'OP01', 'L', 'Leader', ['Red', 'Green']),
  card('OP01-016', 'OP01', 'R', 'Character', ['Red']),
  card('OP01-120', 'OP01', 'SEC', 'Character', ['Red']),
  card('ST03-001', 'ST03', 'L', 'Leader', ['Blue']),
];

describe('collectionStats', () => {
  it('counts collected cards per set, color, category and rarity', () => {
    const s = collectionStats(cards, new Map([['OP01-001', 2], ['OP01-120', 1], ['ST03-001', 0]]));
    expect(s.bySet.get('OP01')).toEqual({ total: 3, collected: 2 });
    expect(s.bySet.get('ST03')).toEqual({ total: 1, collected: 0 });
    expect(s.byColor.get('Red')).toEqual({ total: 3, collected: 2 });
    expect(s.byColor.get('Green')).toEqual({ total: 1, collected: 1 });
    expect(s.byCategory.get('Leader')).toEqual({ total: 2, collected: 1 });
    expect(s.byRarity.get('SEC')).toEqual({ total: 1, collected: 1 });
    expect(s.unique).toBe(2);
    expect(s.copies).toBe(3);
    expect(s.completion).toBe(50);
  });
  it('handles an empty catalog', () => {
    expect(collectionStats([], new Map()).completion).toBe(0);
  });
});
