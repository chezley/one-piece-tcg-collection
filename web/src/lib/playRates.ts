// Read-only lookups over the play-rate dataset. Port of
// OnePieceTCG/DeckBuilding/PlayRates.swift (PlayRateStore).
import type { CardPlayRate, LeaderPlayRates, PlayRateDataset } from './types';

export function leaderStats(ds: PlayRateDataset, leaderId: string): LeaderPlayRates | null {
  return ds.leaders[leaderId] ?? null;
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
