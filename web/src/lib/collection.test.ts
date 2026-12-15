import { describe, expect, it } from 'vitest';
import {
  addOwnedCopies,
  collectionRows,
  printingSplits,
  quantitiesByPrinting,
  quantityOf,
  setOwnedQuantity,
  splitSummary,
  totalsByCard,
} from './collection';
import type { Card, OwnedCard } from './types';

// Same cases as OnePieceTCGTests/CardRepositoryTests.swift and CollectionListTests.swift.
describe('collection', () => {
  it('counts copies per printing, standard art by default', () => {
    let owned = setOwnedQuantity([], 'A', 2, undefined, 't1');
    owned = setOwnedQuantity(owned, 'A', 3, 'A_p1', 't2');
    owned = setOwnedQuantity(owned, 'A', 1, 'A', 't3'); // the base ID means standard art
    expect(owned).toEqual([
      { cardId: 'A', condition: 'Near Mint', quantity: 1, dateAdded: 't1' },
      { cardId: 'A', condition: 'Near Mint', printing: 'A_p1', quantity: 3, dateAdded: 't2' },
    ]);
    expect(quantityOf(owned, 'A')).toBe(4);
    expect(quantityOf(owned, 'A', 'A')).toBe(1);
    expect(quantityOf(owned, 'A', 'A_p1')).toBe(3);
    expect(totalsByCard(owned).get('A')).toBe(4);
    expect([...quantitiesByPrinting(owned, 'A')]).toEqual([['A', 1], ['A_p1', 3]]);
  });

  it('adds and removes copies four at a time, per printing', () => {
    let owned = addOwnedCopies([], 'A', 4, undefined, 't1');
    owned = addOwnedCopies(owned, 'A', 4, 'A', 't2');
    owned = addOwnedCopies(owned, 'A', 1, 'A_p1', 't3');
    expect(quantityOf(owned, 'A', 'A')).toBe(8);
    expect(quantityOf(owned, 'A', 'A_p1')).toBe(1);
    owned = addOwnedCopies(owned, 'A', -4);
    expect(quantityOf(owned, 'A', 'A')).toBe(4);
    expect(owned[0].dateAdded).toBe('t1'); // keeps its place in "Recently added"
    owned = addOwnedCopies(owned, 'A', -4);
    expect(owned).toEqual([{ cardId: 'A', condition: 'Near Mint', printing: 'A_p1', quantity: 1, dateAdded: 't3' }]);
    expect(addOwnedCopies(owned, 'A', -4)).toEqual(owned); // nothing left to remove
    expect(addOwnedCopies(owned, 'A', 0)).toBe(owned);
  });

  it('removes a printing when set to zero, leaving the others', () => {
    let owned = setOwnedQuantity([], 'A', 2, undefined, 't');
    owned = setOwnedQuantity(owned, 'A', 4, 'A_p2', 't');
    expect(setOwnedQuantity(owned, 'A', 0, 'A_p2')).toEqual([{ cardId: 'A', condition: 'Near Mint', quantity: 2, dateAdded: 't' }]);
    expect(setOwnedQuantity(owned, 'A', -1)).toHaveLength(1);
  });

  it('adds together and merges copies saved in different conditions', () => {
    const owned: OwnedCard[] = [
      { cardId: 'A', condition: 'Near Mint', quantity: 2, dateAdded: '2026-01-01' },
      { cardId: 'B', condition: 'Near Mint', quantity: 1, dateAdded: '2026-01-02' },
      { cardId: 'A', condition: 'Damaged', quantity: 1, dateAdded: '2026-01-03' },
    ];
    expect(quantityOf(owned, 'A', 'A')).toBe(3);
    // Editing merges them into one entry in the first one's place, keeping the latest date.
    expect(setOwnedQuantity(owned, 'A', 4)).toEqual([
      { cardId: 'A', condition: 'Near Mint', quantity: 4, dateAdded: '2026-01-03' },
      { cardId: 'B', condition: 'Near Mint', quantity: 1, dateAdded: '2026-01-02' },
    ]);
  });

  it('totals standard and alternate art per card', () => {
    const owned: OwnedCard[] = [
      { cardId: 'A', condition: 'Near Mint', quantity: 1, dateAdded: 't' },
      { cardId: 'A', condition: 'Damaged', quantity: 1, dateAdded: 't' },
      { cardId: 'A', condition: 'Near Mint', printing: 'A_p1', quantity: 2, dateAdded: 't' },
      { cardId: 'A', condition: 'Near Mint', printing: 'A_r1', quantity: 1, dateAdded: 't' },
      { cardId: 'B', condition: 'Near Mint', quantity: 4, dateAdded: 't' },
    ];
    const splits = printingSplits(owned);
    expect(splits.get('A')).toEqual({ standard: 2, alternate: 3, total: 5 });
    expect(splits.get('B')).toEqual({ standard: 4, alternate: 0, total: 4 });
    expect(splitSummary(splits.get('A')!)).toBe('Total 5 · 2 standard · 3 alt art');
  });
});

// Same cases as OnePieceTCGTests/CollectionListTests.swift.
describe('collectionRows', () => {
  const card = (id: string, name: string, traits: string[] = [], rarity = 'C'): Card => ({
    id, name, set: id.slice(0, 4), rarity, category: 'Character', colors: ['Red'], cost: 1, life: null,
    power: null, counter: null, attribute: null, traits, effect: null, trigger: null, image: null, variants: [], products: [],
  });
  const cardsById = new Map([card('OP01-016', 'Nami', ['Straw Hat Crew']), card('OP01-001', 'Zoro', [], 'L'), card('EB01-002', 'Izo')].map((c) => [c.id, c]));
  const owned: OwnedCard[] = [
    { cardId: 'OP01-016', condition: 'Near Mint', quantity: 2, dateAdded: '2026-01-02T00:00:00Z' },
    { cardId: 'OP01-001', condition: 'Near Mint', printing: 'OP01-001_p2', quantity: 1, dateAdded: '2026-01-03T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Damaged', quantity: 1, dateAdded: '2026-01-01T00:00:00Z' },
    { cardId: 'EB01-002', condition: 'Lightly Played', quantity: 3, dateAdded: '2026-01-04T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Near Mint', printing: 'OP01-016_r1', quantity: 1, dateAdded: '2026-01-06T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Near Mint', printing: 'OP01-016_p1', quantity: 1, dateAdded: '2025-12-31T00:00:00Z' },
    { cardId: 'GONE-001', condition: 'Near Mint', quantity: 1, dateAdded: '2026-01-05T00:00:00Z' },
  ];
  const keys = (rows: ReturnType<typeof collectionRows>) => rows.map((r) => `${r.printing}/${r.quantity}`);

  it('adds conditions together: one row per card and printing', () => {
    const nami = collectionRows(owned, cardsById, 'nami', 'number');
    expect(keys(nami)).toEqual(['OP01-016/3', 'OP01-016_p1/1', 'OP01-016_r1/1']);
    expect(nami[0].dateAdded).toBe('2026-01-02T00:00:00Z'); // the most recent of its copies
  });
  it('sorts by most recently added, skipping cards not in the catalog', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'recent'))).toEqual([
      'OP01-016_r1/1', 'EB01-002/3', 'OP01-001_p2/1', 'OP01-016/3', 'OP01-016_p1/1',
    ]);
  });
  it('sorts by card number, then printing (standard, parallels, reprints)', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number'))).toEqual([
      'EB01-002/3', 'OP01-001_p2/1', 'OP01-016/3', 'OP01-016_p1/1', 'OP01-016_r1/1',
    ]);
  });
  it('sorts by name, then number', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'name'))).toEqual([
      'EB01-002/3', 'OP01-016/3', 'OP01-016_p1/1', 'OP01-016_r1/1', 'OP01-001_p2/1',
    ]);
  });
  it('searches like Browse', () => {
    expect(keys(collectionRows(owned, cardsById, 'straw hat', 'number'))).toEqual(['OP01-016/3', 'OP01-016_p1/1', 'OP01-016_r1/1']);
  });
  it('filters standard or alternate art', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'standard'))).toEqual(['EB01-002/3', 'OP01-016/3']);
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'alternate'))).toEqual([
      'OP01-001_p2/1', 'OP01-016_p1/1', 'OP01-016_r1/1',
    ]);
  });
  it('filters by the card\'s rarity, any of several', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'all', ['L']))).toEqual(['OP01-001_p2/1']);
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'standard', ['L', 'C']))).toEqual(['EB01-002/3', 'OP01-016/3']);
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'all', ['SEC']))).toEqual([]);
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'all', []))).toHaveLength(5);
  });
});
