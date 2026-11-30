// Read-only lookups over the play-rate dataset. Port of
// OnePieceTCG/DeckBuilding/PlayRates.swift (PlayRateStore).
import type { CardPlayRate, LeaderPlayRates, PlayRateDataset } from './types';

/** Stats for a Leader with full decklists (card play rates); null otherwise. */
export function leaderStats(ds: PlayRateDataset, leaderId: string): LeaderPlayRates | null {
  const stats = ds.leaders[leaderId];
  return stats && stats.decks > 0 ? stats : null;
}

/** How often a Leader was played: all appearances, including leader-only events. */
export function appearances(ds: PlayRateDataset, leaderId: string): number {
  const stats = ds.leaders[leaderId];
  return stats ? stats.entries ?? stats.decks : 0;
}

/** Share of games won (ties count as games), or null without a record. */
export function winRate(stats: LeaderPlayRates): number | null {
  const games = (stats.wins ?? 0) + (stats.losses ?? 0) + (stats.ties ?? 0);
  return games ? (stats.wins ?? 0) / games : null;
}

/** Leader IDs, most-played first (all appearances), then by card ID. */
export function sortLeadersByPlayRate(ds: PlayRateDataset, leaderIds: string[]): string[] {
  return [...leaderIds].sort((a, b) => appearances(ds, b) - appearances(ds, a) || (a < b ? -1 : a > b ? 1 : 0));
}

export function playRate(ds: PlayRateDataset, cardId: string, leaderId: string): CardPlayRate | null {
  return ds.leaders[leaderId]?.cards[cardId] ?? null;
}

export function sampleSize(ds: PlayRateDataset, leaderId: string): number {
  return ds.leaders[leaderId]?.decks ?? 0;
}

/**
 * Sorts card IDs by play rate with `leaderId`, highest first. Cards without
 * data sort last; ties break on average copies, then card ID.
 */
export function sortByPlayRate(ds: PlayRateDataset, cardIds: string[], leaderId: string): string[] {
  const cards = ds.leaders[leaderId]?.cards ?? {};
  return [...cardIds].sort((a, b) => {
    const l = cards[a];
    const r = cards[b];
    const lr = l?.rate ?? -1;
    const rr = r?.rate ?? -1;
    if (lr !== rr) return rr - lr;
    const lc = l?.avgCopies ?? 0;
    const rc = r?.avgCopies ?? 0;
    if (lc !== rc) return rc - lc;
    return a < b ? -1 : a > b ? 1 : 0;
  });
}

export function percent(value: number): string {
  return `${Math.round(value * 100)}%`;
}
