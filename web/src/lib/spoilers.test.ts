// Same cases as OnePieceTCG/OnePieceTCGTests/SpoilersTests.swift.
import { describe, expect, it } from 'vitest';
import {
  countdownLabel,
  daysUntil,
  filterSpoilerCards,
  revealLabel,
  spoilerAsCard,
  todayISO,
  totalTypes,
  upcomingSets,
  type SpoilerCard,
  type SpoilerSet,
} from './spoilers';

function card(id: string, change: Partial<SpoilerCard> = {}): SpoilerCard {
  return {
    id,
    name: id,
    rarity: 'C',
    category: 'Character',
    colors: ['Red'],
    cost: 1,
    life: null,
    power: 2000,
    counter: 1000,
    attribute: null,
    traits: [],
    effect: null,
    trigger: null,
    imageURL: null,
    ...change,
  };
}

function set(code: string, releaseDate: string, change: Partial<SpoilerSet> = {}): SpoilerSet {
  return {
    id: code.replace('-', ''),
    code,
    name: code,
    kind: 'Booster Pack',
    releaseDate,
    preReleaseDate: null,
    price: null,
    contents: null,
    description: null,
    highlights: [],
    images: [],
    url: 'https://example.com',
    cards: [],
    ...change,
  };
}

describe('daysUntil / countdownLabel', () => {
  it('counts calendar days', () => {
    expect(daysUntil('2026-12-18', '2026-12-02')).toBe(16);
    expect(daysUntil('2027-03-05', '2026-12-02')).toBe(93);
    expect(daysUntil('2026-12-01', '2026-12-02')).toBe(-1);
  });
  it('crosses month and year ends', () => {
    expect(daysUntil('2027-01-01', '2026-12-31')).toBe(1);
    expect(daysUntil('2028-03-01', '2028-02-28')).toBe(2); // leap year
  });
  it('labels the countdown', () => {
    expect(countdownLabel('2026-12-02', '2026-12-02')).toBe('Out today');
    expect(countdownLabel('2026-12-03', '2026-12-02')).toBe('Tomorrow');
    expect(countdownLabel('2026-12-18', '2026-12-02')).toBe('In 16 days');
    expect(countdownLabel('2026-12-01', '2026-12-02')).toBe('Out now');
  });
});

describe('todayISO', () => {
  it('formats the local date', () => {
    expect(todayISO(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05');
  });
});

describe('upcomingSets', () => {
  it('drops released sets and sorts soonest first, then by code', () => {
    const sets = [set('OP-19', '2027-03-05'), set('ST-38', '2026-12-18'), set('OP-18', '2026-11-20'), set('ST-37', '2026-12-18')];
    expect(upcomingSets(sets, '2026-12-02').map((s) => s.code)).toEqual(['ST-37', 'ST-38', 'OP-19']);
  });
  it('keeps a set on its release day', () => {
    expect(upcomingSets([set('ST-37', '2026-12-18')], '2026-12-18')).toHaveLength(1);
    expect(upcomingSets([set('ST-37', '2026-12-18')], '2026-12-19')).toHaveLength(0);
  });
});

describe('totalTypes', () => {
  it('adds up the card types', () => {
    expect(totalTypes('126+1 types in total')).toBe(127);
    expect(totalTypes('16-Cards Booster Pack 88+30 types in total')).toBe(118);
    expect(totalTypes('67 types in total')).toBe(67);
  });
  it('is null when not stated', () => {
    expect(totalTypes('Constructed Deck x 1 (51 cards), DON!! Cards x 10')).toBeNull();
    expect(totalTypes(null)).toBeNull();
  });
});

describe('revealLabel', () => {
  it('says how many cards are out', () => {
    expect(revealLabel(set('OP-19', '2027-03-05', { contents: '126+1 types in total' }))).toBe('No cards revealed yet');
    expect(revealLabel(set('OP-19', '2027-03-05', { contents: '126+1 types in total', cards: [card('OP19-001'), card('OP19-002')] }))).toBe(
      '2 of 127 cards revealed',
    );
    expect(revealLabel(set('ST-37', '2026-12-18', { cards: [card('ST37-001')] }))).toBe('1 card revealed');
  });
});

describe('filterSpoilerCards', () => {
  const cards = [
    card('OP19-002', { name: 'Vegapunk', traits: ['Egghead', 'Scientist'], colors: ['Blue'] }),
    card('OP19-001', { name: 'Monkey.D.Luffy', category: 'Leader', effect: 'Give up to 1 rested DON!! card.', colors: ['Red', 'Green'] }),
    card('OP19-010', { name: 'Lilith', traits: ['Egghead'], colors: ['Red'] }),
  ];
  it('sorts by card ID', () => {
    expect(filterSpoilerCards(cards, '').map((c) => c.id)).toEqual(['OP19-001', 'OP19-002', 'OP19-010']);
  });
  it('matches every word in name, ID, category, trait or effect', () => {
    expect(filterSpoilerCards(cards, 'egghead').map((c) => c.id)).toEqual(['OP19-002', 'OP19-010']);
    expect(filterSpoilerCards(cards, 'EGGHEAD lilith').map((c) => c.id)).toEqual(['OP19-010']);
    expect(filterSpoilerCards(cards, 'leader don!!').map((c) => c.id)).toEqual(['OP19-001']);
    expect(filterSpoilerCards(cards, 'op19-002').map((c) => c.id)).toEqual(['OP19-002']);
  });
  it('filters by color', () => {
    expect(filterSpoilerCards(cards, '', 'Red').map((c) => c.id)).toEqual(['OP19-001', 'OP19-010']);
    expect(filterSpoilerCards(cards, 'egghead', 'Red').map((c) => c.id)).toEqual(['OP19-010']);
  });
});

describe('spoilerAsCard', () => {
  it('keeps the card data and tags the set', () => {
    const c = spoilerAsCard(card('OP19-001', { imageURL: 'https://x/OP19-001.png' }), set('OP-19', '2027-03-05'));
    expect(c.set).toBe('OP19');
    expect(c.products).toEqual(['OP-19']);
    expect(c.image).toBe('https://x/OP19-001.png');
    expect(c.variants).toEqual([]);
  });
});
