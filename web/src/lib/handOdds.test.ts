// Same cases as OnePieceTCG/OnePieceTCGTests/HandOddsTests.swift.
import { describe, expect, it } from 'vitest';
import {
  canDraw,
  canMulligan,
  cardsSeen,
  chanceAtLeastOne,
  chanceWithMulligan,
  choose,
  copiesWhere,
  formatOdds,
  dealHand,
  expandDeck,
  handCards,
  inGroup,
  isSearcher,
  mulligan,
  nextTurn,
  oddsTable,
  seededRandom,
  shuffled,
  type OddsCard,
} from './handOdds';

describe('hypergeometric odds', () => {
  it('computes binomial coefficients', () => {
    expect(choose(50, 5)).toBe(2118760);
    expect(choose(46, 5)).toBe(1370754);
    expect(choose(5, 0)).toBe(1);
    expect(choose(4, 5)).toBe(0);
  });

  it('matches known values for a 50-card deck', () => {
    // 1 − C(46,5)/C(50,5): a 4-of in the opening hand.
    expect(chanceAtLeastOne(50, 4, 5)).toBeCloseTo(0.3530395137, 9);
    expect(chanceAtLeastOne(50, 4, 6)).toBeCloseTo(0.4105471125, 9);
    expect(chanceAtLeastOne(50, 4, 7)).toBeCloseTo(0.4641337386, 9);
    expect(chanceAtLeastOne(50, 4, 8)).toBeCloseTo(0.5139817629, 9);
    expect(chanceAtLeastOne(50, 8, 5)).toBeCloseTo(0.5985066737, 9);
    expect(chanceAtLeastOne(50, 12, 5)).toBeCloseTo(0.7630963394, 9);
    expect(chanceAtLeastOne(50, 1, 5)).toBeCloseTo(0.1, 12);
  });

  it('handles edge cases', () => {
    expect(chanceAtLeastOne(50, 0, 5)).toBe(0);
    expect(chanceAtLeastOne(50, 50, 5)).toBe(1);
    expect(chanceAtLeastOne(50, 4, 0)).toBe(0);
    expect(chanceAtLeastOne(0, 0, 5)).toBe(0);
    // Seeing more cards than the deck holds sees every card.
    expect(chanceAtLeastOne(3, 1, 5)).toBe(1);
  });

  it('mulligans hands without a hit', () => {
    expect(chanceWithMulligan(50, 4, 5)).toBeCloseTo(0.5814421291, 9);
    expect(chanceWithMulligan(50, 4, 8)).toBeCloseTo(0.6855654050, 9);
    expect(chanceWithMulligan(50, 0, 8)).toBe(0);
  });
});

describe('formatOdds', () => {
  it('shows one decimal', () => {
    expect(formatOdds(0.3530395137)).toBe('35.3%');
    expect(formatOdds(0.1)).toBe('10.0%');
    expect(formatOdds(0.99996)).toBe('100.0%');
    expect(formatOdds(0)).toBe('0%');
    expect(formatOdds(1)).toBe('100%');
  });
});

describe('cards seen by turn', () => {
  it('skips the turn-1 draw going first', () => {
    expect([0, 1, 2, 3].map((t) => cardsSeen(t, true))).toEqual([5, 5, 6, 7]);
    expect([0, 1, 2, 3].map((t) => cardsSeen(t, false))).toEqual([5, 6, 7, 8]);
  });

  it('builds the odds table', () => {
    const rows = oddsTable(50, 4, false);
    expect(rows.map((r) => r.label)).toEqual(['Opening hand', 'By turn 1', 'By turn 2', 'By turn 3']);
    expect(rows.map((r) => r.seen)).toEqual([5, 6, 7, 8]);
    expect(rows[3].noMulligan).toBeCloseTo(0.5139817629, 9);
    expect(rows[3].withMulligan).toBeCloseTo(0.6855654050, 9);
    expect(oddsTable(50, 4, true)[1].noMulligan).toBeCloseTo(0.3530395137, 9);
  });
});

describe('groups', () => {
  const lines: Array<{ card: OddsCard; count: number }> = [
    { card: { id: 'A', cost: 1, effect: null }, count: 4 },
    { card: { id: 'B', cost: 2, effect: '[On Play] Look at 5 cards from the top of your deck; reveal up to 1…' }, count: 4 },
    { card: { id: 'C', cost: 2, effect: null }, count: 3 },
    { card: { id: 'D', cost: 4, effect: '[On Play] look at up to 3 cards from the top of your deck' }, count: 2 },
    { card: { id: 'E', cost: 5, effect: 'Look at 5 cards from the top of your opponent’s deck' }, count: 1 },
  ];

  it('finds searchers', () => {
    expect(lines.map((l) => isSearcher(l.card))).toEqual([false, true, false, true, false]);
  });

  it('counts copies per group', () => {
    expect(copiesWhere(lines, (c) => inGroup('cost2', c))).toBe(7);
    expect(copiesWhere(lines, (c) => inGroup('cost1to2', c))).toBe(11);
    expect(copiesWhere(lines, (c) => inGroup('searcher', c))).toBe(6);
    expect(copiesWhere(lines, (c) => c.id === 'A' || c.id === 'E')).toBe(5);
  });
});

describe('simulator', () => {
  it('has a seeded random sequence (mulberry32)', () => {
    const random = seededRandom(42);
    expect(random()).toBeCloseTo(0.6011037519201636, 15);
    expect(random()).toBeCloseTo(0.44829055899754167, 15);
    expect(random()).toBeCloseTo(0.8524657934904099, 15);
    expect(seededRandom(0)()).toBeCloseTo(0.26642920868471265, 15);
    expect(seededRandom(4294967295)()).toBeCloseTo(0.8964226141106337, 15);
  });

  it('shuffles the same way for the same seed', () => {
    expect(shuffled([0, 1, 2, 3, 4, 5, 6, 7, 8, 9], seededRandom(7))).toEqual([6, 5, 8, 1, 2, 3, 4, 7, 9, 0]);
  });

  it('expands a deck in card-ID order', () => {
    expect(expandDeck({ B: 2, A: 1, C: 0 })).toEqual(['A', 'B', 'B']);
  });

  it('deals, mulligans once and draws after the Life cards', () => {
    const random = seededRandom(2026);
    let hand = dealHand({ A: 4, B: 4, C: 2 }, random, false, 2);
    expect(hand.order.join(',')).toBe('B,B,A,C,A,A,C,B,A,B');
    expect(handCards(hand)).toEqual({ opening: ['B', 'B', 'A', 'C', 'A'], drawn: [] });
    expect(canMulligan(hand)).toBe(true);

    hand = mulligan(hand, random);
    expect(hand.order.join(',')).toBe('B,C,C,B,A,A,A,A,B,B');
    expect(canMulligan(hand)).toBe(false);
    expect(mulligan(hand, random)).toBe(hand);

    // Going second: one draw on turn 1, skipping the 2 Life cards.
    hand = nextTurn(hand);
    expect(handCards(hand)).toEqual({ opening: ['B', 'C', 'C', 'B', 'A'], drawn: ['A'] });
    hand = nextTurn(nextTurn(hand));
    expect(handCards(hand).drawn).toEqual(['A', 'B', 'B']);
    expect(canDraw(hand)).toBe(false);
    expect(nextTurn(hand)).toBe(hand);
  });

  it('draws nothing on turn 1 going first', () => {
    const hand = nextTurn(dealHand({ A: 50 }, seededRandom(1), true));
    expect(handCards(hand).drawn).toEqual([]);
    expect(handCards(nextTurn(hand)).drawn).toEqual(['A']);
    expect(canMulligan(hand)).toBe(false);
  });

  it('stops drawing when a small deck runs out', () => {
    const hand = nextTurn(nextTurn(nextTurn(dealHand({ A: 6 }, seededRandom(1), false))));
    expect(handCards(hand)).toEqual({ opening: ['A', 'A', 'A', 'A', 'A'], drawn: [] });
  });
});
