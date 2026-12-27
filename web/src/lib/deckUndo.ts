// Deck builder undo / redo: a history of what each change actually did to the
// deck (its cards and arts before and after), not of what was asked for. An
// add can be refused or capped by the deck rules (4 copies, 50 cards, bans,
// rotation), so undo restores the snapshot from before the change instead of
// replaying the inverse of the request.
//
// Mirrored in OnePieceTCG/OnePieceTCG/DeckBuilding/DeckUndo.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/DeckUndo.kt, with
// the same tests (deckUndo.test.ts, DeckUndoTests.swift, DeckUndoTest.kt).

/** What undo restores: the deck's main-deck cards and its art choices. */
export interface DeckSnapshot {
  /** Card ID -> copies (no zero counts). */
  cards: Record<string, number>;
  /** Card ID -> main printing (`Deck.art`). */
  art: Record<string, string>;
  /** Printing ID -> copies in a mixed art (`Deck.artCopies`). */
  artCopies: Record<string, number>;
}

/** Undo and redo stacks, oldest first: the last entry is the next one to restore. */
export interface UndoHistory {
  undo: DeckSnapshot[];
  redo: DeckSnapshot[];
}

export const EMPTY_HISTORY: UndoHistory = { undo: [], redo: [] };

/** Steps kept; the oldest is dropped past this. */
export const UNDO_LIMIT = 100;

/** The deck's snapshot; absent art fields count as empty and zero counts are left out. */
export function snapshotOf(deck: { cards: Record<string, number>; art?: Record<string, string>; artCopies?: Record<string, number> }): DeckSnapshot {
  const positive = (r: Record<string, number> | undefined) => Object.fromEntries(Object.entries(r ?? {}).filter(([, n]) => n > 0));
  return { cards: positive(deck.cards), art: { ...(deck.art ?? {}) }, artCopies: positive(deck.artCopies) };
}

function sameRecord<T>(a: Record<string, T>, b: Record<string, T>): boolean {
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every((k) => k in b && a[k] === b[k]);
}

export function sameSnapshot(a: DeckSnapshot, b: DeckSnapshot): boolean {
  return sameRecord(a.cards, b.cards) && sameRecord(a.art, b.art) && sameRecord(a.artCopies, b.artCopies);
}

/**
 * The history after a change took the deck from `before` to `after`: `before`
 * goes on the undo stack and the redo stack is cleared. A change that changed
 * nothing (a refused add) leaves the history as it is.
 */
export function recordChange(history: UndoHistory, before: DeckSnapshot, after: DeckSnapshot): UndoHistory {
  if (sameSnapshot(before, after)) return history;
  return { undo: [...history.undo, before].slice(-UNDO_LIMIT), redo: [] };
}

export interface Step {
  history: UndoHistory;
  /** The snapshot to put the deck back to. */
  restore: DeckSnapshot;
}

/** Undo the last change from `current`, or null with nothing to undo. `current` goes on the redo stack. */
export function undo(history: UndoHistory, current: DeckSnapshot): Step | null {
  const restore = history.undo[history.undo.length - 1];
  if (!restore) return null;
  return { history: { undo: history.undo.slice(0, -1), redo: [...history.redo, current] }, restore };
}

/** Redo the last undone change from `current`, or null with nothing to redo. `current` goes back on the undo stack. */
export function redo(history: UndoHistory, current: DeckSnapshot): Step | null {
  const restore = history.redo[history.redo.length - 1];
  if (!restore) return null;
  return { history: { undo: [...history.undo, current].slice(-UNDO_LIMIT), redo: history.redo.slice(0, -1) }, restore };
}

export const canUndo = (history: UndoHistory) => history.undo.length > 0;
export const canRedo = (history: UndoHistory) => history.redo.length > 0;

/**
 * The undo key a key press is: ⌘Z / Ctrl+Z undo; ⌘⇧Z / Ctrl+Shift+Z and
 * Ctrl+Y (⌘Y) redo. `mod` is the platform's command key (⌘ on a Mac, Ctrl
 * elsewhere) held without the other one; Alt makes it no shortcut.
 */
export function undoKey(key: string, mod: boolean, shift: boolean, alt: boolean): 'undo' | 'redo' | null {
  if (!mod || alt) return null;
  const k = key.toLowerCase();
  if (k === 'z') return shift ? 'redo' : 'undo';
  if (k === 'y' && !shift) return 'redo';
  return null;
}
