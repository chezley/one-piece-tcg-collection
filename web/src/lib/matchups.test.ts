// Same cases as OnePieceTCG/OnePieceTCGTests/MatchupsTests.swift.
import { describe, expect, it } from 'vitest';
import { adjustedWinRate, hasTurnOrderData, matchupRows, metaLeaders } from './matchups';
import { EMPTY_PLAY_RATES, type LeaderPlayRates, type PlayRateDataset } from './types';

function leader(entries: number, wins: number, losses: number, ties = 0): LeaderPlayRates {
  return { decks: 0, tournamentDecks: 0, simDecks: 0, entries, wins, losses, ties, cards: {} };
}

const ds: PlayRateDataset = {
  ...EMPTY_PLAY_RATES,
  leaders: {
    BIG: leader(500, 520, 480), // popular, 52%
    HOT: leader(60, 70, 30), // 70% over 100 games
    LUCKY: leader(3, 9, 0), // undefeated, but played 3 times: under 1% play share
    FEW: leader(30, 10, 0), // enough share, but only 10 games
    MID: leader(200, 200, 200), // 50%
    MID2: leader(100, 50, 50), // 50%, less played than MID
  },
  matchups: {
    HOT: {
      BIG: { games: 10, wins: 7 },
      MID: { games: 4, wins: 1, firstGames: 2, firstWins: 1, secondGames: 2, secondWins: 0 },
    },
  },
};

describe('adjustedWinRate', () => {
  it('pulls small samples towards 50%', () => {
    expect(adjustedWinRate(3, 3)).toBeCloseTo(0.5145631, 6);
    expect(adjustedWinRate(300, 500)).toBeCloseTo(0.5833333, 6);
    expect(adjustedWinRate(0, 0)).toBe(0.5);
  });
});

describe('metaLeaders', () => {
  it('ranks by adjusted win rate and drops rarely played Leaders', () => {
    expect(metaLeaders(ds).map((l) => l.id)).toEqual(['HOT', 'BIG', 'MID', 'MID2']);
  });
  it('limits to count', () => {
    expect(metaLeaders(ds, 2).map((l) => l.id)).toEqual(['HOT', 'BIG']);
  });
  it('reports play share and raw win rate', () => {
    const big = metaLeaders(ds).find((l) => l.id === 'BIG')!;
    expect(big.entries).toBe(500);
    expect(big.games).toBe(1000);
    expect(big.playShare).toBeCloseTo(500 / 893, 6);
    expect(big.winRate).toBeCloseTo(0.52, 6);
    expect(big.score).toBeCloseTo(570 / 1100, 6);
  });
  it('is empty without data', () => {
    expect(metaLeaders(EMPTY_PLAY_RATES)).toEqual([]);
  });
});

describe('matchupRows', () => {
  const rows = matchupRows(ds, 'HOT', ['HOT', 'BIG', 'MID', 'MID2']);
  it('skips the Leader itself and keeps the order', () => {
    expect(rows.map((r) => r.opponent)).toEqual(['BIG', 'MID', 'MID2']);
  });
  it('gives overall and turn-order records', () => {
    expect(rows[0]).toEqual({ opponent: 'BIG', overall: { games: 10, wins: 7, winRate: 0.7 }, first: null, second: null });
    expect(rows[1].first).toEqual({ games: 2, wins: 1, winRate: 0.5 });
    expect(rows[1].second).toEqual({ games: 2, wins: 0, winRate: 0 });
  });
  it('has no win rate for unplayed matchups', () => {
    expect(rows[2].overall).toEqual({ games: 0, wins: 0, winRate: null });
  });
});

describe('hasTurnOrderData', () => {
  it('is true only when some matchup records who went first', () => {
    expect(hasTurnOrderData(ds)).toBe(true);
    expect(hasTurnOrderData({ ...ds, matchups: { HOT: { BIG: { games: 1, wins: 1 } } } })).toBe(false);
    expect(hasTurnOrderData(EMPTY_PLAY_RATES)).toBe(false);
  });
});
