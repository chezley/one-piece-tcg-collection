// Meta Leaders and head-to-head matchups from the play-rate dataset.
// Port of OnePieceTCG/DeckBuilding/Matchups.swift; tests mirror
// OnePieceTCGTests/MatchupsTests.swift.
import type { LeaderPlayRates, PlayRateDataset } from './types';

/** How many Leaders the matchup chart shows. */
export const META_SIZE = 20;
/** A Leader needs at least this share of all appearances to be ranked. */
export const MIN_PLAY_SHARE = 0.01;
/** ...and at least this many games on record. */
export const MIN_GAMES = 20;
/**
 * Win rates are pulled towards 50% as if every Leader had also played this
 * many extra games at exactly 50%, so a Leader that went 3-0 doesn't outrank
 * one that went 300-200.
 */
export const PRIOR_GAMES = 100;
/** Matchups with fewer games than this are shown as unreliable. */
export const LOW_SAMPLE_GAMES = 10;

export interface MetaLeader {
  id: string;
  /** Times played, including leader-only events. */
  entries: number;
  /** Share (0...1) of all Leader appearances in the dataset. */
  playShare: number;
  games: number;
  /** Raw win rate (ties count as games). */
  winRate: number;
  /** Win rate adjusted for sample size: the ranking key. */
  score: number;
}

export interface MatchupSplit {
  games: number;
  wins: number;
  /** null without games. */
  winRate: number | null;
}

export interface MatchupRow {
  opponent: string;
  overall: MatchupSplit;
  /** null when no source recorded who went first. */
  first: MatchupSplit | null;
  second: MatchupSplit | null;
}

export function gamesPlayed(stats: LeaderPlayRates): number {
  return (stats.wins ?? 0) + (stats.losses ?? 0) + (stats.ties ?? 0);
}

export function adjustedWinRate(wins: number, games: number, prior: number = PRIOR_GAMES): number {
  return (wins + prior / 2) / (games + prior);
}

/**
 * The `count` best Leaders of the meta: among Leaders with at least
 * MIN_PLAY_SHARE of appearances and MIN_GAMES games, highest adjusted win
 * rate first (ties: more played, then card ID).
 */
export function metaLeaders(ds: PlayRateDataset, count: number = META_SIZE): MetaLeader[] {
  const all = Object.entries(ds.leaders);
  const total = all.reduce((sum, [, s]) => sum + (s.entries ?? s.decks), 0);
  if (!total) return [];
  return all
    .map(([id, s]) => {
      const entries = s.entries ?? s.decks;
      const games = gamesPlayed(s);
      const wins = s.wins ?? 0;
      return {
        id,
        entries,
        playShare: entries / total,
        games,
        winRate: games ? wins / games : 0,
        score: adjustedWinRate(wins, games),
      };
    })
    .filter((l) => l.playShare >= MIN_PLAY_SHARE && l.games >= MIN_GAMES)
    .sort((a, b) => b.score - a.score || b.entries - a.entries || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
    .slice(0, count);
}

function split(games: number, wins: number): MatchupSplit {
  return { games, wins, winRate: games ? wins / games : null };
}

/** `leaderId`'s record against each of `opponents` (itself skipped), in the given order. */
export function matchupRows(ds: PlayRateDataset, leaderId: string, opponents: string[]): MatchupRow[] {
  const vs = ds.matchups?.[leaderId] ?? {};
  return opponents
    .filter((o) => o !== leaderId)
    .map((opponent) => {
      const r = vs[opponent];
      return {
        opponent,
        overall: split(r?.games ?? 0, r?.wins ?? 0),
        first: r?.firstGames != null ? split(r.firstGames, r.firstWins ?? 0) : null,
        second: r?.secondGames != null ? split(r.secondGames, r.secondWins ?? 0) : null,
      };
    });
}

/** Whether any matchup in the dataset records who went first. */
export function hasTurnOrderData(ds: PlayRateDataset): boolean {
  return Object.values(ds.matchups ?? {}).some((vs) => Object.values(vs).some((r) => r.firstGames != null));
}
