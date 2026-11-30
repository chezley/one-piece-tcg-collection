import { describe, expect, it } from 'vitest';
import { addOwned, collectionRows, quantityOf, setOwnedQuantity } from './collection';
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
