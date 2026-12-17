// Same cases as OnePieceTCG/OnePieceTCGTests/SpoilersTests.swift.
import { describe, expect, it } from 'vitest';
import {
  setLinks,
  cardList,
  countdownLabel,
  daysUntil,
  filterCardList,
  filterColors,
  revealLabel,
  sourceName,
  spoilerAsCard,
  todayISO,
  totalTypes,
  upcomingSets,
  type SpoilerCard,
  type SpoilerReveal,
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

function reveal(id: string, name: string, caption: string | null = null): SpoilerReveal {
  return { id, name, caption, image: { id: `reveal-${id}`, url: `https://x/${id}.webp` } };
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

describe('cardList', () => {
  it('merges card-list cards and reveal-site features by number, sorted', () => {
    const s = set('OP-19', '2027-03-05', {
      cards: [card('OP19-010', { name: 'Lilith' }), card('OP19-002', { name: 'Vegapunk' })],
      reveals: [reveal('OP19-002', 'Vegapunk', 'New Leader!'), reveal('OP19-001', 'Monkey.D.Luffy')],
    });
    const list = cardList(s);
    expect(list.map((e) => e.id)).toEqual(['OP19-001', 'OP19-002', 'OP19-010']);
    expect(list[0].card).toBeNull();
    expect(list[0].reveal?.name).toBe('Monkey.D.Luffy');
    expect(list[1].card?.name).toBe('Vegapunk');
    expect(list[1].reveal?.caption).toBe('New Leader!');
    expect(list[2].reveal).toBeNull();
  });
  it('works without reveals (older data)', () => {
    expect(cardList(set('OP-19', '2027-03-05', { cards: [card('OP19-001')] })).map((e) => e.id)).toEqual(['OP19-001']);
    expect(cardList(set('OP-19', '2027-03-05'))).toEqual([]);
  });
});

describe('revealLabel with reveals', () => {
  it('counts reveal-site cards once each', () => {
    const s = set('OP-19', '2027-03-05', {
      contents: '126+1 types in total',
      cards: [card('OP19-002')],
      reveals: [reveal('OP19-002', 'Vegapunk'), reveal('OP19-001', 'Luffy')],
    });
    expect(revealLabel(s)).toBe('2 of 127 cards revealed');
  });
});

describe('setLinks', () => {
  it('adds the community spoiler page last when its cards are used', () => {
    const s = set('ST-37', '2026-12-18', { url: 'https://p', communityURL: 'https://www.optcg.gg/spoilers' });
    expect(setLinks(s)).toEqual([
      { label: 'Official product page', url: 'https://p' },
      { label: 'Spoilers on OPTCG.GG', url: 'https://www.optcg.gg/spoilers' },
    ]);
  });
  it('lists Card Kaizoku before OPTCG.GG when both are used', () => {
    const s = set('EB-06', '2027-01-29', {
      url: 'https://p',
      kaizokuURL: 'https://www.cardkaizoku.com/spoilers/eb06',
      communityURL: 'https://www.optcg.gg/spoilers',
    });
    expect(setLinks(s)).toEqual([
      { label: 'Official product page', url: 'https://p' },
      { label: 'Spoilers on Card Kaizoku', url: 'https://www.cardkaizoku.com/spoilers/eb06' },
      { label: 'Spoilers on OPTCG.GG', url: 'https://www.optcg.gg/spoilers' },
    ]);
  });
  it('lists the reveal site and card list when they exist, then the product page', () => {
    const s = set('OP-19', '2027-03-05', { url: 'https://p', revealURL: 'https://r', cardListURL: 'https://c' });
    expect(setLinks(s)).toEqual([
      { label: "Bandai's reveal site", url: 'https://r' },
      { label: "Bandai's card list", url: 'https://c' },
      { label: 'Official product page', url: 'https://p' },
    ]);
  });
  it('always has the product page', () => {
    expect(setLinks(set('OP-19', '2027-03-05', { url: 'https://p', revealURL: null }))).toEqual([
      { label: 'Official product page', url: 'https://p' },
    ]);
  });
});

describe('filterCardList', () => {
  const entries = cardList(
    set('OP-19', '2027-03-05', {
      cards: [
        card('OP19-002', { name: 'Vegapunk', traits: ['Egghead', 'Scientist'], colors: ['Blue'] }),
        card('OP19-001', { name: 'Monkey.D.Luffy', category: 'Leader', effect: 'Give up to 1 rested DON!! card.', colors: ['Red', 'Green'] }),
        card('OP19-010', { name: 'Lilith', traits: ['Egghead'], colors: ['Red'] }),
      ],
      reveals: [reveal('OP19-020', 'Sentomaru', 'Super Alt-Art Card!')],
    }),
  );
  it('keeps the list order', () => {
    expect(filterCardList(entries, '').map((e) => e.id)).toEqual(['OP19-001', 'OP19-002', 'OP19-010', 'OP19-020']);
  });
  it('matches every word in name, number, category, trait, effect or caption', () => {
    expect(filterCardList(entries, 'egghead').map((e) => e.id)).toEqual(['OP19-002', 'OP19-010']);
    expect(filterCardList(entries, 'EGGHEAD lilith').map((e) => e.id)).toEqual(['OP19-010']);
    expect(filterCardList(entries, 'leader don!!').map((e) => e.id)).toEqual(['OP19-001']);
    expect(filterCardList(entries, 'op19-002').map((e) => e.id)).toEqual(['OP19-002']);
    expect(filterCardList(entries, 'alt-art').map((e) => e.id)).toEqual(['OP19-020']);
  });
  it('filters by color, leaving out reveal-only cards', () => {
    expect(filterCardList(entries, '', 'Red').map((e) => e.id)).toEqual(['OP19-001', 'OP19-010']);
    expect(filterCardList(entries, 'egghead', 'Red').map((e) => e.id)).toEqual(['OP19-010']);
  });
});

describe('filterColors', () => {
  const all = ['Red', 'Green', 'Blue', 'Purple', 'Black', 'Yellow'];
  it("offers only a starter deck's Leader colors, in the usual order", () => {
    const deck = set('ST-38', '2027-01-16', {
      kind: 'Starter Deck',
      cards: [card('ST38-002', { colors: ['Blue'] }), card('ST38-001', { category: 'Leader', colors: ['Black', 'Blue'] })],
    });
    expect(filterColors(deck)).toEqual(['Blue', 'Black']);
  });
  it('offers every color before a starter deck\'s Leader is revealed', () => {
    expect(filterColors(set('ST-38', '2027-01-16', { kind: 'Starter Deck', cards: [card('ST38-002')] }))).toEqual(all);
  });
  it('offers every color for other sets', () => {
    expect(filterColors(set('EB-06', '2027-02-20', { kind: 'Extra Booster', cards: [card('EB06-001', { category: 'Leader', colors: ['Red', 'Black'] })] }))).toEqual(all);
  });
});

describe('sourceName', () => {
  it('names unofficial sources and is null for Bandai data', () => {
    expect(sourceName(card('ST37-001', { source: 'optcg.gg' }))).toBe('OPTCG.GG');
    expect(sourceName(card('EB06-002', { source: 'cardkaizoku.com' }))).toBe('Card Kaizoku');
    expect(sourceName(card('ST37-001', { source: 'other.site' }))).toBe('other.site');
    expect(sourceName(card('ST37-001'))).toBeNull();
    expect(sourceName(null)).toBeNull();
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
