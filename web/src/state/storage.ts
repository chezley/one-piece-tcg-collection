import { USER_DATA_KEYS } from './migrate';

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
  // The collection, decks and games are loaded through migrate.ts (versioned, validated, never overwritten when unreadable).
  collection: USER_DATA_KEYS.collection,
  decks: USER_DATA_KEYS.decks,
  /** Games logged in My games (lib/gameLog.ts); in the backup. */
  games: USER_DATA_KEYS.games,
  theme: 'optcg.theme.v1',
  marketplace: 'optcg.marketplace.v1',
  quickBuyOnlyMissing: 'optcg.quickBuyOnlyMissing.v1',
  practice: 'optcg.practice.v1',
  /** The art picked for each card's binder pocket (lib/binder.ts); in the backup. */
  binderArt: 'optcg.binderArt.v1',
  /** Collection view (list or binder) and binder options: set, pockets per page, alt arts, owned only. */
  binderView: 'optcg.binderView.v1',
  /** How the deck builder shows the deck: 'grid' (default) or 'list'. */
  deckView: 'optcg.deckView.v1',
  /** Keyboard shortcuts on/off and whether the bottom-right hint shows (components/Shortcuts.tsx). */
  shortcuts: 'optcg.shortcuts.v1',
} as const;

/**
 * Asks the browser to keep this site's storage when space runs low (and
 * Safari not to clear it after a week without a visit). Asked once: a
 * granted request stays granted. Failures and refusals are ignored.
 */
export async function requestPersistentStorage(): Promise<void> {
  try {
    const storage = typeof navigator !== 'undefined' ? navigator.storage : undefined;
    if (!storage?.persist) return;
    if (storage.persisted && (await storage.persisted())) return;
    await storage.persist();
  } catch {
    // Not supported or refused: storage still works, just without the guarantee.
  }
}
