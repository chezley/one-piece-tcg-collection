import { describe, expect, it } from 'vitest';
import {
  activeFilterCount,
  EMPTY_FILTERS,
  filterCards,
  filtersFromParams,
  filtersToParams,
  matchesRarities,
  raritiesIn,
  sortRarities,
  toggleRarity,
  toggleValue,
  type CardFilters,
} from './search';
import type { Card } from './types';

// Same cases as OnePieceTCGTests/CardSearchTests.swift and android CardSearchTest.kt: Browse filters the same way everywhere.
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
  card({ id: 'OP02-004', name: 'Kozuki Oden', set: 'OP02', rarity: 'SR', category: 'Character', colors: ['Green', 'Purple'], cost: 7, traits: ['Land of Wano'] }),
];

const ids = (f: Partial<CardFilters>, owned?: Map<string, number>) =>
  filterCards(cards, { ...EMPTY_FILTERS, ...f }, owned).map((c) => c.id);

describe('filterCards', () => {
  it('matches name, number, trait and effect text', () => {
    expect(ids({ query: 'zoro' })).toEqual(['OP01-001']);
    expect(ids({ query: 'st03' })).toEqual(['ST03-001']);
    expect(ids({ query: 'straw hat' })).toEqual(['OP01-001', 'OP01-016']);
    expect(ids({ query: ' on play ' })).toEqual(['OP01-016']);
    expect(ids({})).toHaveLength(6);
  });
  it('combines filters', () => {
    expect(ids({ sets: ['OP01'], categories: ['Character'] })).toEqual(['OP01-016', 'OP01-120']);
    expect(ids({ colors: ['Blue'] })).toEqual(['ST03-001']);
    expect(ids({ rarities: ['L'] })).toEqual(['OP01-001', 'ST03-001']);
  });
  it('shows any of several picked sets, colours and categories', () => {
    expect(ids({ sets: ['ST03', 'EB01'] })).toEqual(['ST03-001', 'EB01-002']);
    expect(ids({ colors: ['Blue', 'Purple'] })).toEqual(['ST03-001', 'OP02-004']);
    expect(ids({ colors: ['Green'] })).toEqual(['OP02-004']);
    expect(ids({ categories: ['Leader', 'Character'] })).toHaveLength(6);
    expect(ids({ sets: ['OP01', 'OP02'], colors: ['Red', 'Green'], categories: ['Character'] })).toEqual([
      'OP01-016',
      'OP01-120',
      'OP02-004',
    ]);
  });
  it('can show owned cards only', () => {
    expect(ids({ ownedOnly: true }, new Map([['OP01-016', 2], ['OP01-120', 0]]))).toEqual(['OP01-016']);
  });
});

describe('filter bookkeeping', () => {
  it('counts each picked filter once and toggles values', () => {
    expect(activeFilterCount(EMPTY_FILTERS)).toBe(0);
    expect(activeFilterCount({ ...EMPTY_FILTERS, query: 'zoro', sets: ['OP01', 'OP02'], colors: ['Red', 'Green'], ownedOnly: true })).toBe(3);
    expect(activeFilterCount({ ...EMPTY_FILTERS, categories: ['Leader'], rarities: ['L'] })).toBe(2);
    expect(toggleValue([], 'Red')).toEqual(['Red']);
    expect(toggleValue(['Red'], 'Green')).toEqual(['Red', 'Green']);
    expect(toggleValue(['Red', 'Green'], 'Red')).toEqual(['Green']);
  });
});

describe('filters in the URL', () => {
  it('round-trips lists', () => {
    const f: CardFilters = {
      ...EMPTY_FILTERS,
      query: 'luffy',
      sets: ['OP09', 'OP10'],
      colors: ['Red', 'Green'],
      categories: ['Leader', 'Character'],
      rarities: ['SR', 'SEC'],
      ownedOnly: true,
    };
    const p = filtersToParams(f);
    expect(p.toString()).toBe('q=luffy&set=OP09%2COP10&color=Red%2CGreen&type=Leader%2CCharacter&rarity=SR%2CSEC&owned=1');
    expect(filtersFromParams(p)).toEqual(f);
    expect(filtersFromParams(new URLSearchParams())).toEqual(EMPTY_FILTERS);
  });
  it('still loads older single-value links, ignoring their cost', () => {
    const old = filtersFromParams(new URLSearchParams('set=OP01&color=Red&type=Leader&rarity=L&cost=4'));
    expect(old).toEqual({ ...EMPTY_FILTERS, sets: ['OP01'], colors: ['Red'], categories: ['Leader'], rarities: ['L'] });
    expect(filtersFromParams(new URLSearchParams('cost=10'))).toEqual(EMPTY_FILTERS);
  });
});

describe('rarity filter', () => {
  it('shows any of several picked rarities, all when none is picked', () => {
    expect(ids({ rarities: ['R', 'SEC'] })).toEqual(['OP01-016', 'OP01-120', 'EB01-002']);
    expect(ids({ rarities: ['SEC'], sets: ['EB01'] })).toEqual([]);
    expect(ids({ rarities: [] })).toHaveLength(6);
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
    expect(raritiesIn(cards)).toEqual(['L', 'R', 'SR', 'SEC']);
  });
});
