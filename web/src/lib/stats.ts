// Collection completion stats for the Stats page. Same as `CollectionStats` on iOS.
import type { Card } from './types';

export interface Completion {
  total: number;
  collected: number;
}

export interface CollectionStats {
  bySet: Map<string, Completion>;
  byColor: Map<string, Completion>;
  byCategory: Map<string, Completion>;
  byRarity: Map<string, Completion>;
  /** Distinct cards owned (any condition). */
  unique: number;
  /** Total copies owned. */
  copies: number;
  /** Whole-number percent of the catalog owned. */
  completion: number;
}

/** `ownedTotals`: card ID -> copies owned across conditions. */
export function collectionStats(cards: Card[], ownedTotals: Map<string, number>): CollectionStats {
  const has = (id: string) => (ownedTotals.get(id) ?? 0) > 0;
  const group = (key: (c: Card) => string[]) => {
    const m = new Map<string, Completion>();
    for (const c of cards)
      for (const k of key(c)) {
        const g = m.get(k) ?? { total: 0, collected: 0 };
        g.total += 1;
        if (has(c.id)) g.collected += 1;
        m.set(k, g);
      }
    return m;
  };
  const unique = [...ownedTotals.values()].filter((n) => n > 0).length;
  return {
    bySet: group((c) => [c.set]),
    byColor: group((c) => c.colors),
    byCategory: group((c) => [c.category]),
    byRarity: group((c) => [c.rarity]),
    unique,
    copies: [...ownedTotals.values()].reduce((s, n) => s + n, 0),
    completion: cards.length ? Math.round((unique / cards.length) * 100) : 0,
  };
}
