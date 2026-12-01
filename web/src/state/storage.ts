// localStorage wrapper that never throws (private mode, blocked storage, quota).
export function load<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(key);
    return raw === null ? fallback : (JSON.parse(raw) as T);
  } catch {
    return fallback;
  }
}

export function save(key: string, value: unknown): void {
  try {
    window.localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Storage unavailable: the session still works, it just won't persist.
  }
}

export const KEYS = {
  collection: 'optcg.collection.v1',
  decks: 'optcg.decks.v1',
  theme: 'optcg.theme.v1',
  marketplace: 'optcg.marketplace.v1',
  quickBuyOnlyMissing: 'optcg.quickBuyOnlyMissing.v1',
} as const;
