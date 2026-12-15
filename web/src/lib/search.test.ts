import { describe, expect, it } from 'vitest';
import { EMPTY_FILTERS, filterCards, matchesRarities, raritiesIn, sortRarities, toggleRarity, type CardFilters } from './search';
import type { Card } from './types';

// Same cases as OnePieceTCGTests/CardSearchTests.swift: Browse filters the same way on both platforms.
const card = (c: Partial<Card> & Pick<Card, 'id' | 'name' | 'set' | 'rarity' | 'category'>): Card => ({
  colors: ['Red'], cost: null, life: null, power: null, counter: null, attribute: null, traits: [], effect: null,
  trigger: null, image: null, variants: [], products: [], ...c,
});

const cards: Card[] = [
  card({ id: 'OP01-001', name: 'Roronoa Zoro', set: 'OP01', rarity: 'L', category: 'Leader', life: 5, traits: ['Supernovas', 'Straw Hat Crew'] }),
  card({ id: 'OP01-016', name: 'Nami', set: 'OP01', rarity: 'R', category: 'Character', cost: 1, traits: ['Straw Hat Crew'], effect: '[On Play] Look at 5 cards' }),
  card({ id: 'OP01-120', name: 'Shanks', set: 'OP01', rarity: 'SEC', category: 'Character', cost: 10, traits: ['Red-Haired Pirates'] }),
  card({ id: 'ST03-001', name: 'Crocodile', set: 'ST03', rarity: 'L', category: 'Leader', colors: ['Blue'], life: 5, traits: ['Baroque Works'] }),
  card({ id: 'EB01-002', name: 'Izo', set: 'EB01', rarity: 'R', category: 'Character', cost: 5, traits: ['Land of Wano'] }),
];

const ids = (f: Partial<CardFilters>, owned?: Map<string, number>) =>
  filterCards(cards, { ...EMPTY_FILTERS, ...f }, owned).map((c) => c.id);

describe('filterCards', () => {
  it('matches name, number, trait and effect text', () => {
    expect(ids({ query: 'zoro' })).toEqual(['OP01-001']);
    expect(ids({ query: 'st03' })).toEqual(['ST03-001']);
    expect(ids({ query: 'straw hat' })).toEqual(['OP01-001', 'OP01-016']);
    expect(ids({ query: ' on play ' })).toEqual(['OP01-016']);
    expect(ids({})).toHaveLength(5);
  });
  it('combines filters', () => {
    expect(ids({ set: 'OP01', category: 'Character' })).toEqual(['OP01-016', 'OP01-120']);
    expect(ids({ color: 'Blue' })).toEqual(['ST03-001']);
    expect(ids({ rarities: ['L'] })).toEqual(['OP01-001', 'ST03-001']);
  });
  it('uses life for Leaders, and 10 means 10 or more', () => {
    expect(ids({ cost: 5 })).toEqual(['OP01-001', 'ST03-001', 'EB01-002']);
    expect(ids({ cost: 10 })).toEqual(['OP01-120']);
  });
  it('can show owned cards only', () => {
    expect(ids({ ownedOnly: true }, new Map([['OP01-016', 2], ['OP01-120', 0]]))).toEqual(['OP01-016']);
  });
});

describe('rarity filter', () => {
  it('shows any of several picked rarities, all when none is picked', () => {
    expect(ids({ rarities: ['R', 'SEC'] })).toEqual(['OP01-016', 'OP01-120', 'EB01-002']);
    expect(ids({ rarities: ['SEC'], set: 'EB01' })).toEqual([]);
    expect(ids({ rarities: [] })).toHaveLength(5);
    expect(matchesRarities({ rarity: 'SR' }, [])).toBe(true);
    expect(matchesRarities({ rarity: 'SR' }, ['R'])).toBe(false);
  });
  it('toggles rarities, keeping display order', () => {
    expect(toggleRarity([], 'SEC')).toEqual(['SEC']);
    expect(toggleRarity(['SEC'], 'C')).toEqual(['C', 'SEC']);
    expect(toggleRarity(['C', 'SEC'], 'C')).toEqual(['SEC']);
    expect(sortRarities(['ZZ', 'P', 'L', 'AA'])).toEqual(['L', 'P', 'AA', 'ZZ']);
  });
  it('lists the rarities present, in display order', () => {
    expect(raritiesIn(cards)).toEqual(['L', 'R', 'SEC']);
  });
});
