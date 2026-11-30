import { describe, expect, it } from 'vitest';
import { sortByPlayRate } from './playRates';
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
