import { describe, expect, it } from 'vitest';
import {
  addOwned,
  collectionRows,
  entryLabel,
  printingOfEntry,
  printingSplits,
  splitSummary,
  quantitiesByPrinting,
  quantityOf,
  setOwnedQuantity,
  totalsByCard,
} from './collection';
import type { Card, OwnedCard } from './types';

describe('collection', () => {
  it('keeps conditions separate', () => {
    let owned = addOwned([], 'A', 'Near Mint', 2, 't');
    owned = addOwned(owned, 'A', 'Damaged', 1, 't');
    owned = addOwned(owned, 'A', 'Near Mint', 1, 't');
    expect(owned).toHaveLength(2);
    expect(quantityOf(owned, 'A')).toBe(4);
    expect(quantityOf(owned, 'A', 'Near Mint')).toBe(3);
  });
  it('rejects non-positive quantities', () => {
    expect(() => addOwned([], 'A', 'Near Mint', 0)).toThrow(RangeError);
    expect(() => addOwned([], 'A', 'Near Mint', -2)).toThrow(RangeError);
  });
  it('removes an entry when set to zero', () => {
    const owned = addOwned([], 'A', 'Near Mint', 2, 't');
    expect(setOwnedQuantity(owned, 'A', 'Near Mint', 0)).toEqual([]);
    expect(quantityOf(setOwnedQuantity(owned, 'A', 'Near Mint', 5), 'A')).toBe(5);
  });
});

// Same cases as OnePieceTCGTests/CollectionListTests.swift.
describe('collectionRows', () => {
  const card = (id: string, name: string, traits: string[] = []): Card => ({
    id, name, set: id.slice(0, 4), rarity: 'C', category: 'Character', colors: ['Red'], cost: 1, life: null,
    power: null, counter: null, attribute: null, traits, effect: null, trigger: null, image: null, variants: [], products: [],
  });
  const cardsById = new Map([card('OP01-016', 'Nami', ['Straw Hat Crew']), card('OP01-001', 'Zoro'), card('EB01-002', 'Izo')].map((c) => [c.id, c]));
  const owned: OwnedCard[] = [
    { cardId: 'OP01-016', condition: 'Near Mint', quantity: 2, dateAdded: '2026-01-02T00:00:00Z' },
    { cardId: 'OP01-001', condition: 'Near Mint', quantity: 1, dateAdded: '2026-01-03T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Damaged', quantity: 1, dateAdded: '2026-01-01T00:00:00Z' },
    { cardId: 'EB01-002', condition: 'Lightly Played', quantity: 3, dateAdded: '2026-01-04T00:00:00Z' },
    { cardId: 'GONE-001', condition: 'Near Mint', quantity: 1, dateAdded: '2026-01-05T00:00:00Z' },
  ];
  const keys = (rows: ReturnType<typeof collectionRows>) => rows.map((r) => `${r.card.id}/${r.entry.condition}`);

  it('sorts by most recently added, skipping cards not in the catalog', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'recent'))).toEqual([
      'EB01-002/Lightly Played', 'OP01-001/Near Mint', 'OP01-016/Near Mint', 'OP01-016/Damaged',
    ]);
  });
  it('sorts by card number, then condition', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number'))).toEqual([
      'EB01-002/Lightly Played', 'OP01-001/Near Mint', 'OP01-016/Damaged', 'OP01-016/Near Mint',
    ]);
  });
  it('sorts by name, then number', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'name'))).toEqual([
      'EB01-002/Lightly Played', 'OP01-016/Near Mint', 'OP01-016/Damaged', 'OP01-001/Near Mint',
    ]);
  });
  it('searches like Browse', () => {
    expect(keys(collectionRows(owned, cardsById, 'straw hat', 'number'))).toEqual(['OP01-016/Damaged', 'OP01-016/Near Mint']);
  });
});

// Same cases as OnePieceTCGTests/CardRepositoryTests.swift (printings) and CollectionListTests.swift.
describe('printings in the collection', () => {
  it('keeps standard and alternate art copies separate', () => {
    let owned = addOwned([], 'A', 'Near Mint', 2, 't');
    owned = addOwned(owned, 'A', 'Near Mint', 1, 't', 'A_p1');
    owned = addOwned(owned, 'A', 'Near Mint', 1, 't', 'A_p1');
    owned = addOwned(owned, 'A', 'Near Mint', 1, 't', 'A'); // the base ID means standard art
    expect(owned).toEqual([
      { cardId: 'A', condition: 'Near Mint', quantity: 3, dateAdded: 't' },
      { cardId: 'A', condition: 'Near Mint', printing: 'A_p1', quantity: 2, dateAdded: 't' },
    ]);
    expect(quantityOf(owned, 'A')).toBe(5);
    expect(quantityOf(owned, 'A', 'Near Mint', 'A')).toBe(3);
    expect(quantityOf(owned, 'A', undefined, 'A_p1')).toBe(2);
    expect(totalsByCard(owned).get('A')).toBe(5);
    expect([...quantitiesByPrinting(owned, 'A')]).toEqual([['A', 3], ['A_p1', 2]]);
  });
  it('sets and removes one printing without touching the other', () => {
    let owned = addOwned([], 'A', 'Near Mint', 2, 't');
    owned = setOwnedQuantity(owned, 'A', 'Near Mint', 4, 't', 'A_p2');
    expect(quantityOf(owned, 'A', 'Near Mint', 'A_p2')).toBe(4);
    owned = setOwnedQuantity(owned, 'A', 'Near Mint', 0, 't', 'A_p2');
    expect(owned).toEqual([{ cardId: 'A', condition: 'Near Mint', quantity: 2, dateAdded: 't' }]);
  });
  it('treats entries saved before printings as standard art', () => {
    const legacy: OwnedCard[] = [{ cardId: 'A', condition: 'Damaged', quantity: 1, dateAdded: 't' }];
    expect(printingOfEntry(legacy[0])).toBe('A');
    expect(setOwnedQuantity(legacy, 'A', 'Damaged', 3, 't')).toEqual([{ cardId: 'A', condition: 'Damaged', quantity: 3, dateAdded: 't' }]);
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
    expect(splits.get('A')).toEqual({ standard: 2, alternate: 3, total: 5, printings: 3 });
    expect(splits.get('B')).toEqual({ standard: 4, alternate: 0, total: 4, printings: 1 });
    expect(splitSummary(splits.get('A')!)).toBe('Total 5 · 2 standard · 3 alt art');
  });
  it('labels entries', () => {
    expect(entryLabel({ cardId: 'A', condition: 'Near Mint' })).toBe('Near Mint');
    expect(entryLabel({ cardId: 'A', condition: 'Near Mint', printing: 'A_p1' })).toBe('Parallel 1 · Near Mint');
    expect(entryLabel({ cardId: 'A', condition: 'Damaged', printing: 'A_r1' })).toBe('Reprint 1 · Damaged');
  });

  const card = (id: string, name: string): Card => ({
    id, name, set: id.slice(0, 4), rarity: 'C', category: 'Character', colors: ['Red'], cost: 1, life: null,
    power: null, counter: null, attribute: null, traits: [], effect: null, trigger: null, image: null, variants: [], products: [],
  });
  const cardsById = new Map([card('OP01-016', 'Nami'), card('OP01-001', 'Zoro')].map((c) => [c.id, c]));
  const owned: OwnedCard[] = [
    { cardId: 'OP01-016', condition: 'Near Mint', printing: 'OP01-016_r1', quantity: 1, dateAdded: '2026-01-01T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Near Mint', quantity: 2, dateAdded: '2026-01-02T00:00:00Z' },
    { cardId: 'OP01-016', condition: 'Damaged', printing: 'OP01-016_p1', quantity: 1, dateAdded: '2026-01-03T00:00:00Z' },
    { cardId: 'OP01-001', condition: 'Near Mint', printing: 'OP01-001_p2', quantity: 1, dateAdded: '2026-01-04T00:00:00Z' },
  ];
  const keys = (rows: ReturnType<typeof collectionRows>) => rows.map((r) => `${printingOfEntry(r.entry)}/${r.entry.condition}`);

  it('sorts by number, then printing (standard, parallels, reprints), then condition', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number'))).toEqual([
      'OP01-001_p2/Near Mint', 'OP01-016/Near Mint', 'OP01-016_p1/Damaged', 'OP01-016_r1/Near Mint',
    ]);
  });
  it('filters standard or alternate art', () => {
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'standard'))).toEqual(['OP01-016/Near Mint']);
    expect(keys(collectionRows(owned, cardsById, '', 'number', 'alternate'))).toEqual([
      'OP01-001_p2/Near Mint', 'OP01-016_p1/Damaged', 'OP01-016_r1/Near Mint',
    ]);
  });
});
