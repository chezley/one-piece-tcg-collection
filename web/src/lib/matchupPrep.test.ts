// Same cases as OnePieceTCG/OnePieceTCGTests/MatchupPrepTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/MatchupPrepTest.kt.
import { describe, expect, it } from 'vitest';
import { answersFor, canHit, hasBlocker, hasRush, keyCards, matchupPrep, prepOpponents, removals, type PrepCard } from './matchupPrep';
import { EMPTY_PLAY_RATES, type LeaderPlayRates, type PlayRateDataset } from './types';

function card(id: string, category: string, cost: number | null, power: number | null, effect: string | null = null, trigger: string | null = null): PrepCard {
  return { id, category, cost, power, effect, trigger };
}

function leader(entries: number, decks: number, cards: LeaderPlayRates['cards'] = {}): LeaderPlayRates {
  return { decks, tournamentDecks: decks, simDecks: 0, entries, cards };
}

const rate = (r: number, copies = 4) => ({ rate: r, avgCopies: copies, tournamentRate: null, simRate: null });

describe('removals', () => {
  it('reads K.O. with a cost limit', () => {
    expect(removals("[On Play] K.O. up to 1 of your opponent's Characters with a cost of 4 or less.")).toEqual([
      { kind: 'ko', characters: true, stages: false, maxCost: 4, exactCost: null, maxPower: null, restedOnly: false },
    ]);
  });
  it('reads base cost, power and base power limits', () => {
    expect(removals("K.O. up to 2 of your opponent's Characters with a base cost of 3 or less.")[0].maxCost).toBe(3);
    expect(removals("K.O. up to 1 of your opponent's Characters with 3000 power or less.")[0].maxPower).toBe(3000);
    expect(removals("Return up to 1 of your opponent's Characters with a base power of 3000 or less to the owner's hand.")[0]).toMatchObject({
      kind: 'bounce',
      maxPower: 3000,
    });
  });
  it('reads an exact cost and rested-only targets', () => {
    expect(removals("K.O. up to 1 of your opponent's Stages with a cost of 7.")[0]).toMatchObject({ kind: 'ko', characters: false, stages: true, exactCost: 7, maxCost: null });
    expect(removals("K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.")[0]).toMatchObject({ restedOnly: true, maxCost: 5 });
  });
  it('reads return to hand, bottom of deck, trash and rest', () => {
    expect(removals("Return up to 1 of your opponent's Characters to the owner's hand.")[0]).toMatchObject({ kind: 'bounce', maxCost: null });
    expect(removals("Place up to 1 Character with a base cost of 1 at the bottom of the owner's deck.")[0]).toMatchObject({ kind: 'bottom', exactCost: 1 });
    expect(removals("Trash up to 1 of your opponent's Characters with a cost of 2 or less.")[0]).toMatchObject({ kind: 'trash', maxCost: 2 });
    expect(removals("Rest up to 1 of your opponent's cards.")[0]).toMatchObject({ kind: 'rest', characters: true, stages: true });
  });
  it('reads every clause and curly apostrophes', () => {
    const r = removals("• Rest up to 1 of your opponent’s Characters with a cost of 5 or less.\n• K.O. up to 1 of your opponent's rested Characters with a cost of 5 or less.");
    expect(r.map((x) => x.kind)).toEqual(['rest', 'ko']);
  });
  it('skips conditions it cannot judge and effects on your own cards', () => {
    expect(removals("K.O. up to 1 of your opponent's Characters with a cost equal to or less than the number of your opponent's Life cards.")).toEqual([]);
    expect(removals("K.O. up to 2 of your opponent's Characters with a total power of 4000 or less.")).toEqual([]);
    expect(removals("K.O. up to 1 of your opponent's Characters with a cost of 6 or more.")).toEqual([]);
    expect(removals('Rest up to 1 of your Characters.')).toEqual([]);
    expect(removals("Return up to 1 Character card from your trash to your hand.")).toEqual([]);
    expect(removals("Place up to 1 Character card from your trash at the bottom of your deck.")).toEqual([]);
    expect(removals(null)).toEqual([]);
  });
});

describe('keywords', () => {
  it('finds Blocker and Rush as keywords only', () => {
    expect(hasBlocker(card('B', 'Character', 2, 3000, '[Blocker] (After your opponent declares an attack, you may rest this card.)'))).toBe(true);
    expect(hasBlocker(card('B', 'Character', 2, 3000, 'If you have 3 Life, this Character gains [Blocker].'))).toBe(true);
    expect(hasBlocker(card('B', 'Character', 2, 3000, 'Your opponent cannot activate [Blocker].'))).toBe(false);
    expect(hasRush(card('R', 'Character', 5, 6000, '[Rush] (This card can attack on the turn in which it is played.)'))).toBe(true);
    expect(hasRush(card('R', 'Character', 5, 6000, '[On Play] Draw 1 card.\n[Rush]'))).toBe(true);
    expect(hasRush(card('R', 'Character', 5, 6000, null))).toBe(false);
  });
});

describe('canHit', () => {
  const ko4 = removals("K.O. up to 1 of your opponent's Characters with a cost of 4 or less.")[0];
  it('compares cost and power', () => {
    expect(canHit(ko4, card('T', 'Character', 4, 5000))).toBe(true);
    expect(canHit(ko4, card('T', 'Character', 5, 5000))).toBe(false);
    const p = removals("K.O. up to 1 of your opponent's Characters with 5000 power or less.")[0];
    expect(canHit(p, card('T', 'Character', 9, 5000))).toBe(true);
    expect(canHit(p, card('T', 'Character', 1, 6000))).toBe(false);
  });
  it('only hits the categories it names', () => {
    expect(canHit(ko4, card('S', 'Stage', 1, null))).toBe(false);
    expect(canHit(ko4, card('E', 'Event', 1, null))).toBe(false);
    const stage = removals("K.O. up to 1 of your opponent's Stages with a cost of 3 or less.")[0];
    expect(canHit(stage, card('S', 'Stage', 1, null))).toBe(true);
    expect(canHit(stage, card('T', 'Character', 1, 1000))).toBe(false);
  });
});

describe('answersFor', () => {
  const yours = [
    card('REST', 'Character', 3, 4000, "[On Play] Rest up to 1 of your opponent's Characters with a cost of 6 or less."),
    card('KO', 'Event', 2, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 5 or less."),
    card('WALL', 'Character', 2, 2000, '[Blocker] (After your opponent declares an attack, you may rest this card.)'),
    card('SMALL', 'Event', 1, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 2 or less."),
    card('TRIG', 'Event', 1, null, null, "Return up to 1 of your opponent's Characters with a cost of 5 or less to the owner's hand."),
    card('RESTED', 'Event', 1, null, "[Main] K.O. up to 1 of your opponent's rested Characters with a cost of 6 or less."),
  ];
  it('lists strongest answers first, rested-only last', () => {
    const threat = card('T', 'Character', 5, 7000, '[Rush]');
    expect(answersFor(threat, yours).map((a) => [a.cardId, a.kind, a.restedOnly])).toEqual([
      ['KO', 'ko', false],
      ['TRIG', 'bounce', false],
      ['REST', 'rest', false],
      ['WALL', 'blocker', false],
      ['RESTED', 'ko', true],
    ]);
  });
  it('lists Blockers only against Rush', () => {
    const threat = card('T', 'Character', 6, 7000);
    expect(answersFor(threat, yours).map((a) => a.cardId)).toEqual(['REST', 'RESTED']);
  });
  it('gives each card its best answer once', () => {
    const both = card('BOTH', 'Character', 4, 5000, "[On Play] Rest up to 1 of your opponent's Characters.\n[When Attacking] K.O. up to 1 of your opponent's Characters with a cost of 3 or less.");
    expect(answersFor(card('T', 'Character', 3, 4000), [both])).toEqual([{ cardId: 'BOTH', kind: 'ko', restedOnly: false }]);
    expect(answersFor(card('T', 'Character', 4, 4000), [both])).toEqual([{ cardId: 'BOTH', kind: 'rest', restedOnly: false }]);
  });
});

const ds: PlayRateDataset = {
  ...EMPTY_PLAY_RATES,
  leaders: {
    ME: leader(300, 100),
    BIG: leader(500, 200, { BIG_A: rate(1, 4), BIG_B: rate(1, 3), BIG_E: rate(0.9, 2), BIG_C: rate(0.6), BIG_RARE: rate(0.2), MISSING: rate(0.95) }),
    MID: leader(200, 50, { MID_A: rate(0.8) }),
    TIE: leader(200, 0),
    TINY: leader(5, 5),
  },
  matchups: {
    ME: {
      BIG: { games: 40, wins: 22, firstGames: 20, firstWins: 12, secondGames: 20, secondWins: 10 },
    },
  },
};

describe('prepOpponents', () => {
  it('most played first, own Leader and rarely played Leaders left out', () => {
    expect(prepOpponents(ds, 'ME')).toEqual([
      { id: 'BIG', playShare: 500 / 1205 },
      { id: 'MID', playShare: 200 / 1205 },
      { id: 'TIE', playShare: 200 / 1205 },
    ]);
    expect(prepOpponents(ds, 'ME', 1).map((o) => o.id)).toEqual(['BIG']);
    expect(prepOpponents(EMPTY_PLAY_RATES, 'ME')).toEqual([]);
  });
});

describe('keyCards', () => {
  it('most played first, then more copies, then card ID; rare cards left out', () => {
    expect(keyCards(ds, 'BIG').map((k) => k.cardId)).toEqual(['BIG_A', 'BIG_B', 'MISSING', 'BIG_E', 'BIG_C']);
    expect(keyCards(ds, 'BIG', 2).map((k) => k.cardId)).toEqual(['BIG_A', 'BIG_B']);
    expect(keyCards(ds, 'NOBODY')).toEqual([]);
  });
});

describe('matchupPrep', () => {
  const cards: Record<string, PrepCard> = {
    ME: card('ME', 'Leader', null, 5000, "[Activate: Main] K.O. up to 1 of your opponent's Characters with a cost of 1 or less."),
    KO3: card('KO3', 'Event', 1, null, "[Main] K.O. up to 1 of your opponent's Characters with a cost of 3 or less."),
    BIG_A: card('BIG_A', 'Character', 1, 2000),
    BIG_B: card('BIG_B', 'Character', 7, 9000, '[Rush]'),
    BIG_E: card('BIG_E', 'Event', 2, null),
    BIG_C: card('BIG_C', 'Stage', 1, null),
    MID_A: card('MID_A', 'Character', 3, 5000),
  };
  const prep = matchupPrep(ds, 'ME', ['ME', 'KO3', 'UNKNOWN'], (id) => cards[id]);

  it('covers the likely opponents with your record', () => {
    expect(prep.map((r) => r.opponent)).toEqual(['BIG', 'MID', 'TIE']);
    expect(prep[0].lists).toBe(200);
    expect(prep[0].record.overall).toEqual({ games: 40, wins: 22, winRate: 0.55 });
    expect(prep[0].record.first?.winRate).toBe(0.6);
    expect(prep[1].record.overall.winRate).toBeNull();
    expect(prep[2].threats).toEqual([]);
  });
  it('lists key cards found in the catalog with your answers', () => {
    expect(prep[0].threats.map((t) => [t.cardId, t.answerable, t.answers.map((a) => a.cardId)])).toEqual([
      ['BIG_A', true, ['ME', 'KO3']],
      ['BIG_B', true, []],
      ['BIG_E', false, []],
      ['BIG_C', true, []],
    ]);
    expect(prep[0].threats[0]).toMatchObject({ rate: 1, avgCopies: 4 });
    expect(prep[1].threats.map((t) => t.answers.map((a) => a.cardId))).toEqual([['KO3']]);
  });
});
