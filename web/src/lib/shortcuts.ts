// Keyboard shortcuts: the cheat sheet's catalog, its filter, and the key matching.
//
// The catalog, the filter and moving through lists (nextItemIndex, adjacentCard)
// are mirrored in OnePieceTCG/OnePieceTCG/App/Shortcuts.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Shortcuts.kt (with
// the same tests). iOS and Android list their own key combos (⌘1 … on iPad,
// Ctrl+1 … on Android); the web additionally has `g` sequences and j / k.

export type Platform = 'mac' | 'other';

/** Pages with their own group of shortcuts in the cheat sheet. */
export type ShortcutPage = 'browse' | 'collection' | 'deck' | 'card' | 'other';

export interface Shortcut {
  label: string;
  /** Key caps, in order. Joining words ("then", "to", "or") are shown as text, not as keys. */
  keys: string[];
}

export interface ShortcutGroup {
  id: 'page' | 'anywhere' | 'goto' | 'lists' | 'card' | 'deck' | 'binder';
  title: string;
  /** The group of the page you're on: listed first and highlighted. */
  current: boolean;
  shortcuts: Shortcut[];
}

/** Words between keys ("g then b", "1 to 7"): shown as text, not key caps. */
export const KEY_WORDS: ReadonlySet<string> = new Set(['then', 'to', 'or']);

/** The tabs in nav order (App.tsx TABS), with the letter `g` + letter goes to. */
export const TAB_SHORTCUTS = [
  { label: 'Browse', letter: 'b', path: '/' },
  { label: 'Decks', letter: 'd', path: '/decks' },
  { label: 'Practice', letter: 'p', path: '/practice' },
  { label: 'Tournaments', letter: 't', path: '/tournaments' },
  { label: 'Collection', letter: 'c', path: '/collection' },
  { label: 'Stats', letter: 's', path: '/stats' },
  { label: 'Settings', letter: ',', path: '/settings' },
] as const;

/** How long after `g` the second key still counts. */
export const SEQUENCE_TIMEOUT_MS = 1000;

export function platformOf(userAgent: string): Platform {
  return /Mac|iPhone|iPad|iPod/.test(userAgent) ? 'mac' : 'other';
}

/** The modifier shown for ⌘ / Ctrl shortcuts. */
export function modKey(platform: Platform): string {
  return platform === 'mac' ? '⌘' : 'Ctrl';
}

export function pageForPath(pathname: string): ShortcutPage {
  if (pathname === '/' || pathname === '') return 'browse';
  if (pathname === '/collection') return 'collection';
  if (/^\/decks\/[^/]+$/.test(pathname)) return 'deck';
  if (/^\/card\/[^/]+$/.test(pathname)) return 'card';
  return 'other';
}

const PAGE_NAMES: Record<Exclude<ShortcutPage, 'other'>, string> = {
  browse: 'Browse',
  collection: 'Collection',
  deck: 'Deck builder',
  card: 'Card',
};

/** Which group is "this page" for each page. */
const PAGE_GROUP: Record<Exclude<ShortcutPage, 'other'>, ShortcutGroup['id']> = {
  browse: 'lists',
  collection: 'lists',
  deck: 'deck',
  card: 'card',
};

/**
 * Every group of the cheat sheet, the page you're on first ("This page ·
 * Browse"), then Anywhere, Go to and the other pages' groups.
 */
export function shortcutGroups(page: ShortcutPage, platform: Platform): ShortcutGroup[] {
  const mod = modKey(platform);
  const group = (id: ShortcutGroup['id'], title: string, shortcuts: Shortcut[]): ShortcutGroup => ({ id, title, current: false, shortcuts });
  const all: ShortcutGroup[] = [
    group('anywhere', 'Anywhere', [
      { label: 'Show shortcuts', keys: ['?'] },
      { label: 'Search', keys: ['/', 'or', mod, 'K'] },
      { label: 'Close or clear search', keys: ['Esc'] },
      { label: 'Back', keys: platform === 'mac' ? ['⌘', '['] : ['Alt', '←'] },
    ]),
    group('goto', 'Go to', [
      ...TAB_SHORTCUTS.map((t) => ({ label: t.label, keys: ['g', 'then', t.letter] })),
      { label: 'Tab by position', keys: ['1', 'to', '7'] },
    ]),
    group('lists', 'Card lists', [
      { label: 'Move around', keys: ['←', '↑', '→', '↓'] },
      { label: 'Next / previous card', keys: ['j', 'k'] },
      { label: 'Open card', keys: ['Enter'] },
      { label: 'Add / remove a copy', keys: ['+', '−'] },
    ]),
    group('card', 'Card details', [
      { label: 'Previous / next card', keys: ['←', '→'] },
      { label: 'Add / remove a copy', keys: ['+', '−'] },
    ]),
    group('deck', 'Deck builder', [
      { label: 'Move around', keys: ['j', 'k'] },
      { label: 'Add / remove a copy', keys: ['+', '−'] },
      { label: 'Test hand', keys: ['h'] },
      { label: 'New hand (in Test hand)', keys: ['n'] },
      { label: 'Undo', keys: [mod, 'Z'] },
      { label: 'Redo', keys: platform === 'mac' ? ['⌘', '⇧', 'Z'] : ['Ctrl', 'Y'] },
    ]),
    group('binder', 'Binder', [
      { label: 'Turn page', keys: ['←', '→'] },
      { label: 'First / last page', keys: ['Home', 'End'] },
    ]),
  ];
  if (page === 'other') return all;
  const currentId = PAGE_GROUP[page];
  const current = all.find((g) => g.id === currentId)!;
  return [
    { ...current, current: true, title: `This page · ${PAGE_NAMES[page]}` },
    ...all.filter((g) => g.id !== currentId),
  ];
}

/** The groups with only the shortcuts whose label (or group title) contains the query; empty groups left out. */
export function filterShortcutGroups(groups: ShortcutGroup[], query: string): ShortcutGroup[] {
  const q = query.trim().toLowerCase();
  if (!q) return groups;
  return groups
    .map((g) => (g.title.toLowerCase().includes(q) ? g : { ...g, shortcuts: g.shortcuts.filter((s) => s.label.toLowerCase().includes(q)) }))
    .filter((g) => g.shortcuts.length > 0);
}

// ---------- Key matching ----------

export type ShortcutAction = { type: 'help' } | { type: 'search' } | { type: 'tab'; index: number };

export interface KeyInput {
  key: string;
  ctrlKey: boolean;
  metaKey: boolean;
  altKey: boolean;
  /** Focus is in a text field, select or editable element. */
  typing: boolean;
  /** Milliseconds, e.g. KeyboardEvent.timeStamp. */
  time: number;
}

export interface SequenceState {
  /** `g` was pressed at this time, waiting for the second key. */
  pendingSince: number | null;
}

export const NO_SEQUENCE: SequenceState = { pendingSince: null };

export interface MatchResult {
  action: ShortcutAction | null;
  state: SequenceState;
  /** The key belongs to a shortcut (an action, or the `g` that starts one): stop the browser's default. */
  consumed: boolean;
}

/**
 * The app-wide shortcut a key press triggers, if any. Single keys never fire
 * while typing in a field or with Ctrl / ⌘ / Alt held; ⌘K (Ctrl+K) works
 * everywhere. Browser shortcuts (⌘F, ⌘L, ⌘R, ⌘T, ⌘W…) are left alone.
 */
export function matchShortcut(input: KeyInput, state: SequenceState, platform: Platform): MatchResult {
  const none = (next: SequenceState = NO_SEQUENCE): MatchResult => ({ action: null, state: next, consumed: false });
  const hit = (action: ShortcutAction): MatchResult => ({ action, state: NO_SEQUENCE, consumed: true });
  const mod = platform === 'mac' ? input.metaKey : input.ctrlKey;
  const otherMod = platform === 'mac' ? input.ctrlKey : input.metaKey;
  if (mod && !otherMod && !input.altKey && input.key.toLowerCase() === 'k') return hit({ type: 'search' });
  if (input.typing || input.ctrlKey || input.metaKey || input.altKey) return none();

  const pending = state.pendingSince !== null && input.time - state.pendingSince <= SEQUENCE_TIMEOUT_MS;
  if (pending) {
    const index = TAB_SHORTCUTS.findIndex((t) => t.letter === input.key.toLowerCase());
    if (index >= 0) return hit({ type: 'tab', index });
    // Any other key ends the sequence and counts on its own.
  }
  if (input.key === 'g') return { action: null, state: { pendingSince: input.time }, consumed: true };
  if (input.key === '?') return hit({ type: 'help' });
  if (input.key === '/') return hit({ type: 'search' });
  if (/^[1-9]$/.test(input.key)) {
    const index = Number(input.key) - 1;
    if (index < TAB_SHORTCUTS.length) return hit({ type: 'tab', index });
  }
  return none();
}

// ---------- Moving around a list or grid ----------

export type Direction = 'up' | 'down' | 'left' | 'right' | 'next' | 'previous';

export interface ItemBox {
  top: number;
  left: number;
}

/**
 * The item to focus next in a list or grid of items laid out at these
 * positions (in document order). With nothing focused (`current` -1) every
 * direction starts at the first item. Up and down move to the nearest row
 * above / below, to the item closest horizontally; left / right and
 * next / previous move one item in order. Returns `current` at the edges.
 */
export function nextItemIndex(boxes: ItemBox[], current: number, direction: Direction): number {
  if (boxes.length === 0) return -1;
  if (current < 0 || current >= boxes.length) return 0;
  if (direction === 'next' || direction === 'right') return Math.min(current + 1, boxes.length - 1);
  if (direction === 'previous' || direction === 'left') return Math.max(current - 1, 0);
  const here = boxes[current];
  const below = direction === 'down';
  const rowTops = boxes.map((b) => b.top).filter((top) => (below ? top > here.top + 1 : top < here.top - 1));
  if (rowTops.length === 0) return current;
  const rowTop = below ? Math.min(...rowTops) : Math.max(...rowTops);
  let best = current;
  let bestDistance = Infinity;
  boxes.forEach((b, i) => {
    if (Math.abs(b.top - rowTop) > 1) return;
    const distance = Math.abs(b.left - here.left);
    if (distance < bestDistance) {
      best = i;
      bestDistance = distance;
    }
  });
  return best;
}

/** The card before / after `id` in `list`, or null at either end or when `id` isn't in it. */
export function adjacentCard(list: readonly string[], id: string, delta: 1 | -1): string | null {
  const index = list.indexOf(id);
  if (index < 0) return null;
  return list[index + delta] ?? null;
}

/** A key that adds (+1) or removes (-1) a copy: + or = (same key without Shift), - or −. */
export function copyDelta(key: string): 1 | -1 | null {
  if (key === '+' || key === '=') return 1;
  if (key === '-' || key === '−' || key === '_') return -1;
  return null;
}
