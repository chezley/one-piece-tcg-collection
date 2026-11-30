import { describe, expect, it } from 'vitest';
import { appearances, leaderStats, sortByPlayRate, sortLeadersByPlayRate, winRate } from './playRates';
import { EMPTY_PLAY_RATES, type PlayRateDataset } from './types';

const ds: PlayRateDataset = {
  ...EMPTY_PLAY_RATES,
  leaders: {
    L: {
      decks: 10,
      tournamentDecks: 5,
      simDecks: 5,
      cards: {
        a: { rate: 0.5, avgCopies: 2, tournamentRate: null, simRate: null },
        b: { rate: 0.9, avgCopies: 4, tournamentRate: null, simRate: null },
        c: { rate: 0.5, avgCopies: 3, tournamentRate: null, simRate: null },
      },
    },
  },
};

describe('sortByPlayRate', () => {
  it('sorts by rate, then copies, then id; unplayed last', () => {
    expect(sortByPlayRate(ds, ['z', 'a', 'y', 'c', 'b'], 'L')).toEqual(['b', 'c', 'a', 'y', 'z']);
  });
  it('falls back to id order for unknown leaders', () => {
    expect(sortByPlayRate(ds, ['b', 'a'], 'nope')).toEqual(['a', 'b']);
  });
});

describe('leader-only data', () => {
  const mixed: PlayRateDataset = {
    ...EMPTY_PLAY_RATES,
    leaders: {
      // Many leader-only appearances, few full lists.
      A: { decks: 2, tournamentDecks: 2, simDecks: 0, entries: 50, tournamentEntries: 2, simEntries: 48, wins: 30, losses: 10, ties: 0, cards: { x: { rate: 1, avgCopies: 4, tournamentRate: 1, simRate: null } } },
      // Only leader-only appearances: no card play rates.
      B: { decks: 0, tournamentDecks: 0, simDecks: 0, entries: 20, tournamentEntries: 0, simEntries: 20, wins: 5, losses: 5, ties: 0, cards: {} },
      // Old dataset without entries: falls back to decks.
      C: { decks: 10, tournamentDecks: 5, simDecks: 5, cards: {} },
    },
  };
  it('orders leaders by all appearances', () => {
    expect(sortLeadersByPlayRate(mixed, ['C', 'B', 'D', 'A'])).toEqual(['A', 'B', 'C', 'D']);
    expect(appearances(mixed, 'C')).toBe(10);
    expect(appearances(mixed, 'D')).toBe(0);
  });
  it('only offers card play rates for leaders with full decklists', () => {
    expect(leaderStats(mixed, 'A')?.decks).toBe(2);
    expect(leaderStats(mixed, 'B')).toBeNull();
  });
  it('computes a game win rate', () => {
    expect(winRate(mixed.leaders.A)).toBe(0.75);
    expect(winRate(mixed.leaders.C)).toBeNull();
  });
});
