import { describe, expect, it } from 'vitest';
import {
  adjacentCard,
  copyDelta,
  filterShortcutGroups,
  matchShortcut,
  modKey,
  nextItemIndex,
  NO_SEQUENCE,
  pageForPath,
  platformOf,
  SEQUENCE_TIMEOUT_MS,
  shortcutGroups,
  TAB_SHORTCUTS,
  type KeyInput,
  type ShortcutGroup,
} from './shortcuts';

const key = (k: string, extra: Partial<KeyInput> = {}): KeyInput => ({
  key: k,
  ctrlKey: false,
  metaKey: false,
  altKey: false,
  typing: false,
  time: 1000,
  ...extra,
});

describe('platform', () => {
  it('detects Apple devices', () => {
    expect(platformOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0)')).toBe('mac');
    expect(platformOf('Mozilla/5.0 (Windows NT 10.0; Win64; x64)')).toBe('other');
    expect(platformOf('Mozilla/5.0 (X11; Linux x86_64)')).toBe('other');
  });
  it('shows ⌘ on Mac and Ctrl elsewhere', () => {
    expect(modKey('mac')).toBe('⌘');
    expect(modKey('other')).toBe('Ctrl');
  });
});

describe('pageForPath', () => {
  it('maps routes to pages', () => {
    expect(pageForPath('/')).toBe('browse');
    expect(pageForPath('/collection')).toBe('collection');
    expect(pageForPath('/decks/abc')).toBe('deck');
    expect(pageForPath('/card/OP01-001')).toBe('card');
    expect(pageForPath('/decks')).toBe('other');
    expect(pageForPath('/settings')).toBe('other');
  });
});

describe('shortcutGroups', () => {
  it('lists the page you are on first, highlighted', () => {
    const groups = shortcutGroups('browse', 'mac');
    expect(groups[0]).toMatchObject({ id: 'lists', current: true, title: 'This page · Browse' });
    expect(groups.filter((g) => g.current)).toHaveLength(1);
    expect(groups.map((g) => g.id)).toEqual(['lists', 'anywhere', 'goto', 'card', 'deck', 'binder']);
  });
  it('has no current group on other pages', () => {
    const groups = shortcutGroups('other', 'other');
    expect(groups.some((g) => g.current)).toBe(false);
    expect(groups.map((g) => g.id)).toEqual(['anywhere', 'goto', 'lists', 'card', 'deck', 'binder']);
  });
  it('uses the deck builder and card groups on their pages', () => {
    expect(shortcutGroups('deck', 'mac')[0]).toMatchObject({ id: 'deck', title: 'This page · Deck builder' });
    expect(shortcutGroups('card', 'mac')[0]).toMatchObject({ id: 'card', title: 'This page · Card' });
    expect(shortcutGroups('collection', 'mac')[0]).toMatchObject({ id: 'lists', title: 'This page · Collection' });
  });
  it('lists undo and redo in the deck builder', () => {
    const deck = (p: 'mac' | 'other') => shortcutGroups('deck', p)[0].shortcuts;
    expect(deck('mac').find((s) => s.label === 'Undo')!.keys).toEqual(['⌘', 'Z']);
    expect(deck('mac').find((s) => s.label === 'Redo')!.keys).toEqual(['⌘', '⇧', 'Z']);
    expect(deck('other').find((s) => s.label === 'Undo')!.keys).toEqual(['Ctrl', 'Z']);
    expect(deck('other').find((s) => s.label === 'Redo')!.keys).toEqual(['Ctrl', 'Y']);
  });
  it('shows the platform modifier and back keys', () => {
    const anywhere = (p: 'mac' | 'other') => shortcutGroups('other', p).find((g) => g.id === 'anywhere')!.shortcuts;
    expect(anywhere('mac').find((s) => s.label === 'Search')!.keys).toEqual(['/', 'or', '⌘', 'K']);
    expect(anywhere('other').find((s) => s.label === 'Search')!.keys).toEqual(['/', 'or', 'Ctrl', 'K']);
    expect(anywhere('mac').find((s) => s.label === 'Back')!.keys).toEqual(['⌘', '[']);
    expect(anywhere('other').find((s) => s.label === 'Back')!.keys).toEqual(['Alt', '←']);
  });
  it('lists every tab under Go to', () => {
    const goTo = shortcutGroups('other', 'mac').find((g) => g.id === 'goto')!;
    expect(goTo.shortcuts.map((s) => s.label)).toEqual([...TAB_SHORTCUTS.map((t) => t.label), 'Tab by position']);
    expect(goTo.shortcuts[0].keys).toEqual(['g', 'then', 'b']);
  });
});

describe('filterShortcutGroups', () => {
  const groups: ShortcutGroup[] = [
    { id: 'anywhere', title: 'Anywhere', current: false, shortcuts: [{ label: 'Show shortcuts', keys: ['?'] }, { label: 'Search', keys: ['/'] }] },
    { id: 'binder', title: 'Binder', current: false, shortcuts: [{ label: 'Turn page', keys: ['←', '→'] }, { label: 'First / last page', keys: ['Home', 'End'] }] },
  ];
  it('returns everything for an empty query', () => {
    expect(filterShortcutGroups(groups, '  ')).toBe(groups);
  });
  it('keeps matching shortcuts, case-insensitively, and drops empty groups', () => {
    expect(filterShortcutGroups(groups, 'SEARCH')).toEqual([{ ...groups[0], shortcuts: [{ label: 'Search', keys: ['/'] }] }]);
  });
  it('keeps a whole group when its title matches', () => {
    expect(filterShortcutGroups(groups, 'binder')).toEqual([groups[1]]);
  });
  it('matches across groups', () => {
    expect(filterShortcutGroups(groups, 'page').map((g) => g.shortcuts.map((s) => s.label))).toEqual([['Turn page', 'First / last page']]);
  });
  it('returns nothing when nothing matches', () => {
    expect(filterShortcutGroups(groups, 'zzz')).toEqual([]);
  });
});

describe('matchShortcut', () => {
  it('opens the cheat sheet with ?', () => {
    expect(matchShortcut(key('?'), NO_SEQUENCE, 'mac')).toMatchObject({ action: { type: 'help' }, consumed: true });
  });
  it('focuses search with / and with ⌘K / Ctrl+K', () => {
    expect(matchShortcut(key('/'), NO_SEQUENCE, 'mac').action).toEqual({ type: 'search' });
    expect(matchShortcut(key('k', { metaKey: true }), NO_SEQUENCE, 'mac').action).toEqual({ type: 'search' });
    expect(matchShortcut(key('k', { ctrlKey: true }), NO_SEQUENCE, 'other').action).toEqual({ type: 'search' });
    // The other platform's modifier is left to the browser.
    expect(matchShortcut(key('k', { ctrlKey: true }), NO_SEQUENCE, 'mac').action).toBeNull();
    expect(matchShortcut(key('k', { metaKey: true }), NO_SEQUENCE, 'other').action).toBeNull();
  });
  it('lets ⌘K work while typing, but not single keys', () => {
    expect(matchShortcut(key('k', { metaKey: true, typing: true }), NO_SEQUENCE, 'mac').action).toEqual({ type: 'search' });
    expect(matchShortcut(key('/', { typing: true }), NO_SEQUENCE, 'mac')).toMatchObject({ action: null, consumed: false });
    expect(matchShortcut(key('?', { typing: true }), NO_SEQUENCE, 'mac').action).toBeNull();
    expect(matchShortcut(key('g', { typing: true }), NO_SEQUENCE, 'mac').consumed).toBe(false);
  });
  it('leaves browser shortcuts alone', () => {
    for (const k of ['f', 'l', 'r', 't', 'w', '1']) {
      expect(matchShortcut(key(k, { metaKey: true }), NO_SEQUENCE, 'mac')).toMatchObject({ action: null, consumed: false });
      expect(matchShortcut(key(k, { ctrlKey: true }), NO_SEQUENCE, 'other')).toMatchObject({ action: null, consumed: false });
    }
    expect(matchShortcut(key('ArrowLeft', { altKey: true }), NO_SEQUENCE, 'other').consumed).toBe(false);
  });
  it('goes to a tab by its number', () => {
    expect(matchShortcut(key('1'), NO_SEQUENCE, 'mac').action).toEqual({ type: 'tab', index: 0 });
    expect(matchShortcut(key('7'), NO_SEQUENCE, 'mac').action).toEqual({ type: 'tab', index: 6 });
    expect(matchShortcut(key('8'), NO_SEQUENCE, 'mac').action).toBeNull();
    expect(matchShortcut(key('0'), NO_SEQUENCE, 'mac').action).toBeNull();
  });
  it('goes to a tab with g then a letter', () => {
    const first = matchShortcut(key('g', { time: 100 }), NO_SEQUENCE, 'mac');
    expect(first).toMatchObject({ action: null, consumed: true, state: { pendingSince: 100 } });
    TAB_SHORTCUTS.forEach((t, index) => {
      const second = matchShortcut(key(t.letter, { time: 300 }), first.state, 'mac');
      expect(second).toMatchObject({ action: { type: 'tab', index }, consumed: true, state: NO_SEQUENCE });
    });
  });
  it('drops the sequence after the timeout', () => {
    const first = matchShortcut(key('g', { time: 100 }), NO_SEQUENCE, 'mac');
    expect(matchShortcut(key('d', { time: 100 + SEQUENCE_TIMEOUT_MS + 1 }), first.state, 'mac')).toMatchObject({ action: null, consumed: false, state: NO_SEQUENCE });
    expect(matchShortcut(key('d', { time: 100 + SEQUENCE_TIMEOUT_MS }), first.state, 'mac').action).toEqual({ type: 'tab', index: 1 });
  });
  it('lets another key after g count on its own', () => {
    const first = matchShortcut(key('g', { time: 100 }), NO_SEQUENCE, 'mac');
    expect(matchShortcut(key('?', { time: 200 }), first.state, 'mac').action).toEqual({ type: 'help' });
    expect(matchShortcut(key('x', { time: 200 }), first.state, 'mac')).toMatchObject({ action: null, state: NO_SEQUENCE });
  });
  it('starts a new sequence with g g', () => {
    const first = matchShortcut(key('g', { time: 100 }), NO_SEQUENCE, 'mac');
    const again = matchShortcut(key('g', { time: 200 }), first.state, 'mac');
    expect(again.state).toEqual({ pendingSince: 200 });
  });
  it('cancels the sequence when typing starts', () => {
    const first = matchShortcut(key('g', { time: 100 }), NO_SEQUENCE, 'mac');
    expect(matchShortcut(key('b', { time: 200, typing: true }), first.state, 'mac')).toMatchObject({ action: null, state: NO_SEQUENCE });
  });
});

describe('nextItemIndex', () => {
  // A grid of 3 columns: 0 1 2 / 3 4 5 / 6 7.
  const grid = [0, 1, 2, 3, 4, 5, 6, 7].map((i) => ({ top: Math.floor(i / 3) * 200, left: (i % 3) * 150 }));
  it('starts at the first item when nothing is focused', () => {
    expect(nextItemIndex(grid, -1, 'down')).toBe(0);
    expect(nextItemIndex(grid, -1, 'previous')).toBe(0);
    expect(nextItemIndex([], -1, 'down')).toBe(-1);
  });
  it('moves by one item left / right and next / previous', () => {
    expect(nextItemIndex(grid, 4, 'right')).toBe(5);
    expect(nextItemIndex(grid, 4, 'left')).toBe(3);
    expect(nextItemIndex(grid, 2, 'next')).toBe(3);
    expect(nextItemIndex(grid, 3, 'previous')).toBe(2);
  });
  it('moves by a row up and down, keeping the column', () => {
    expect(nextItemIndex(grid, 1, 'down')).toBe(4);
    expect(nextItemIndex(grid, 4, 'down')).toBe(7);
    expect(nextItemIndex(grid, 7, 'up')).toBe(4);
  });
  it('goes to the nearest item of a shorter last row', () => {
    expect(nextItemIndex(grid, 5, 'down')).toBe(7);
  });
  it('stays put at the edges', () => {
    expect(nextItemIndex(grid, 0, 'up')).toBe(0);
    expect(nextItemIndex(grid, 0, 'left')).toBe(0);
    expect(nextItemIndex(grid, 7, 'right')).toBe(7);
    expect(nextItemIndex(grid, 6, 'down')).toBe(6);
  });
  it('works as a plain list', () => {
    const list = [0, 1, 2].map((i) => ({ top: i * 60, left: 0 }));
    expect(nextItemIndex(list, 0, 'down')).toBe(1);
    expect(nextItemIndex(list, 2, 'up')).toBe(1);
  });
});

describe('adjacentCard', () => {
  const list = ['OP01-001', 'OP01-002', 'OP01-003'];
  it('steps through the list', () => {
    expect(adjacentCard(list, 'OP01-002', 1)).toBe('OP01-003');
    expect(adjacentCard(list, 'OP01-002', -1)).toBe('OP01-001');
  });
  it('stops at the ends and for cards not in the list', () => {
    expect(adjacentCard(list, 'OP01-003', 1)).toBeNull();
    expect(adjacentCard(list, 'OP01-001', -1)).toBeNull();
    expect(adjacentCard(list, 'ST01-001', 1)).toBeNull();
  });
});

describe('copyDelta', () => {
  it('reads + / = as add and - / − as remove', () => {
    expect(copyDelta('+')).toBe(1);
    expect(copyDelta('=')).toBe(1);
    expect(copyDelta('-')).toBe(-1);
    expect(copyDelta('−')).toBe(-1);
    expect(copyDelta('a')).toBeNull();
  });
});
