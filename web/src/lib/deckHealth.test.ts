// Same cases as OnePieceTCG/OnePieceTCGTests/DeckHealthTests.swift.
import { describe, expect, it } from 'vitest';
import {
  averageMetrics,
  benchmark,
  curveLabel,
  deckMetrics,
  formatMetric,
  formatOne,
  formatThousands,
  healthNotes,
  isBlocker,
  type HealthCard,
} from './deckHealth';
import type { TournamentEvent } from './tournaments';

const card = (id: string, over: Partial<HealthCard> = {}): HealthCard => ({
  id,
  category: 'Character',
  cost: 2,
  counter: 1000,
  trigger: null,
  effect: null,
  ...over,
});

const CARDS: Record<string, HealthCard> = {
  C1: card('C1', { cost: 1, counter: 1000 }),
  C2: card('C2', { cost: 2, counter: 2000 }),
  C5: card('C5', { cost: 5, counter: null, effect: '[Blocker] (After your opponent declares an attack…)' }),
  C12: card('C12', { cost: 12, counter: null }),
  E1: card('E1', { category: 'Event', cost: 1, counter: null, trigger: 'Activate this card’s [Main] effect.' }),
  S1: card('S1', { category: 'Stage', cost: 1, counter: null }),
  G1: card('G1', { cost: 3, counter: 1000, effect: '[DON!! x1] This Character gains [Blocker].' }),
};
const lookup = (id: string) => CARDS[id];

const event = (standings: TournamentEvent['standings']): TournamentEvent => ({
  id: 'e',
  name: 'Event',
  date: '2026-11-01',
  kind: 'regional',
  country: null,
  format: 'OP17',
  players: 64,
  url: '',
  standings,
});

describe('deckMetrics', () => {
  it('counts the curve, counters, Triggers, Blockers and card types', () => {
    const m = deckMetrics({ C1: 4, C2: 4, C5: 2, C12: 1, E1: 3, S1: 1, G1: 2, XX: 4 }, lookup);
    expect(m.cards).toBe(17); // XX is not in the catalog
    expect(m.curve).toEqual([0, 8, 4, 2, 0, 2, 0, 0, 0, 0, 1]);
    expect(m.counterTotal).toBe(4 * 1000 + 4 * 2000 + 2 * 1000);
    expect(m.counter1000).toBe(6);
    expect(m.counter2000).toBe(4);
    expect(m.noCounter).toBe(7);
    expect(m.triggers).toBe(3);
    expect(m.blockers).toBe(2);
    expect(m.characters).toBe(13);
    expect(m.events).toBe(3);
    expect(m.stages).toBe(1);
    expect(m.averageCost).toBeCloseTo((4 + 8 + 10 + 12 + 3 + 1 + 6) / 17, 9);
  });

  it('is all zeros for an empty deck', () => {
    const m = deckMetrics({}, lookup);
    expect(m.cards).toBe(0);
    expect(m.averageCost).toBe(0);
    expect(m.curve.every((n) => n === 0)).toBe(true);
  });

  it('only counts the [Blocker] keyword itself', () => {
    expect(isBlocker(CARDS.C5)).toBe(true);
    expect(isBlocker(card('x', { effect: '[On Play] Draw 1 card.\n[Blocker]' }))).toBe(true);
    expect(isBlocker(CARDS.G1)).toBe(false);
    expect(isBlocker(card('x'))).toBe(false);
  });
});

describe('benchmark', () => {
  const events = [
    event([
      { place: 1, player: 'a', leader: 'L1', cards: { C1: 4, C2: 4 } },
      { place: 2, player: 'b', leader: 'L1', cards: { C1: 8 } },
      { place: 9, player: 'c', leader: 'L1', cards: { C12: 8 } },
      { place: 3, player: 'd', leader: 'L2', cards: { C5: 8 } },
      { place: 4, player: 'e', leader: 'L1' },
    ]),
    event([{ place: 12, player: 'f', leader: 'L3', cards: { E1: 4 } }]),
  ];

  it('averages the top-8 lists for the Leader', () => {
    const b = benchmark(events, 'L1', lookup)!;
    expect(b.lists).toBe(2);
    expect(b.topCut).toBe(true);
    expect(b.metrics.counterTotal).toBe((12000 + 8000) / 2);
    expect(b.metrics.counter1000).toBe(6);
    expect(b.metrics.counter2000).toBe(2);
    expect(b.metrics.curve[1]).toBe(6);
  });

  it('falls back to every list when none made the top 8', () => {
    const b = benchmark(events, 'L3', lookup)!;
    expect(b.lists).toBe(1);
    expect(b.topCut).toBe(false);
    expect(b.metrics.events).toBe(4);
  });

  it('is null for a Leader without lists', () => {
    expect(benchmark(events, 'L9', lookup)).toBeNull();
    expect(averageMetrics([])).toBeNull();
  });
});

describe('healthNotes', () => {
  const avg = deckMetrics({ C1: 6, C2: 4, E1: 2 }, lookup); // 14,000 counter, 6 +1000, 4 +2000
  const bench = { metrics: avg, lists: 5, topCut: true };

  it('is empty when the deck matches the benchmark', () => {
    expect(healthNotes(avg, bench)).toEqual([]);
  });

  it('explains big gaps in plain language', () => {
    const deck = deckMetrics({ C5: 8, E1: 4 }, lookup);
    expect(healthNotes(deck, bench)).toEqual([
      'You run 14,000 less counter than the average top-8 list (avg 14,000).',
      'Your curve is higher than the average top-8 list: average cost 3.7 vs 1.3.',
      'You run 6 fewer +1000 counter cards than the average top-8 list (avg 6).',
      'You run 4 fewer +2000 counter cards than the average top-8 list (avg 4).',
      'You run 10 more cards without a counter than the average top-8 list (avg 2).',
      'You run 8 more Blockers than the average top-8 list (avg 0).',
    ]);
  });

  it('names the reference when no top-8 lists exist', () => {
    const deck = deckMetrics({ C1: 6, C2: 4, E1: 2, S1: 3 }, lookup);
    expect(healthNotes(deck, { ...bench, topCut: false })).toEqual([
      'You run 3 more Stages than the average tournament list (avg 0).',
    ]);
  });
});

describe('formatting', () => {
  it('formats numbers the same on every platform', () => {
    expect(formatOne(8.46)).toBe('8.5');
    expect(formatOne(9)).toBe('9');
    expect(formatOne(8.96)).toBe('9');
    expect(formatThousands(14000)).toBe('14,000');
    expect(formatThousands(1234567.4)).toBe('1,234,567');
    expect(formatThousands(950)).toBe('950');
    expect(formatMetric('counterTotal', 21377.55)).toBe('21,378');
    expect(formatMetric('triggers', 2.25)).toBe('2.3');
    expect(curveLabel(0)).toBe('0');
    expect(curveLabel(10)).toBe('10+');
  });
});
