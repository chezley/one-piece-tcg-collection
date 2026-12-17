// Same cases as OnePieceTCGTests/SyncTests.swift and android/.../domain/SyncTest.kt.
import { describe, expect, it } from 'vitest';
import {
  applyPushResults, describeSummary, firstSyncMessage, firstSyncPreview, keepUnknownCards, knownVersions, lastSyncedText, mergeBinderArt, mergeCollection, mergeDeck, mergeGame,
  normalizeCollection, normalizeDeck, parseRemoteBody, reconcile, sameBody, toDocs,
  type BaseDoc, type RemoteDoc, type SyncData, type SyncSettings,
} from './sync';
import type { LoggedGame } from './gameLog';
import type { Deck, OwnedCard } from './types';

const D1 = '2026-12-01T10:00:00.000Z';
const D2 = '2026-12-02T10:00:00.000Z';
const D3 = '2026-12-03T10:00:00.000Z';

const own = (cardId: string, quantity: number, dateAdded = D1, printing?: string): OwnedCard =>
  printing ? { cardId, condition: 'Near Mint', quantity, dateAdded, printing } : { cardId, condition: 'Near Mint', quantity, dateAdded };
const deck = (id: string, updatedAt = D1, cards: Record<string, number> = { 'OP01-016': 4 }, name = 'Luffy'): Deck =>
  ({ id, name, leaderId: 'OP01-001', cards, createdAt: D1, updatedAt });
const SETTINGS: SyncSettings = { marketplace: 'cardmarket', quickBuyOnlyMissing: false };
const game = (id: string, date = '2026-12-01', loggedAt = D1): LoggedGame =>
  ({ id, date, leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: false, venue: 'locals', loggedAt });
const data = (collection: OwnedCard[], decks: Deck[] = [], settings = SETTINGS, games: LoggedGame[] = [], binderArt: Record<string, string> = {}): SyncData =>
  ({ collection, decks, games, settings, binderArt });
/** The bases a device has after syncing `d` at version 1. */
const synced = (d: SyncData): Record<string, BaseDoc> => Object.fromEntries(Object.entries(toDocs(d)).map(([id, body]) => [id, { version: 1, body }]));
const remote = (id: string, version: number, body: unknown, deleted = false): RemoteDoc => ({ id, version, body, deleted });

describe('normal form', () => {
  it('merges entries of the same card, condition and printing, drops empty ones and sorts', () => {
    expect(normalizeCollection([own('OP02-001', 1), own('OP01-001', 2, D2), own('OP01-001', 1, '2026-12-01T10:00:00Z'), own('OP01-002', 0), own('OP01-001', 1, D1, 'OP01-001_p1')]))
      .toEqual([own('OP01-001', 3, D1), own('OP01-001', 1, D1, 'OP01-001_p1'), own('OP02-001', 1)]);
  });

  it('writes decks the same way on every platform', () => {
    const messy: Deck = { ...deck('a'), cards: { 'OP01-017': 0, 'OP01-016': 4 }, art: {}, artCopies: { 'OP01-016_p1': 0 }, format: 'tournament', updatedAt: '2026-12-01T10:00:00Z' };
    expect(normalizeDeck(messy)).toEqual(deck('a'));
    expect(sameBody(normalizeDeck({ ...deck('a'), cards: { b: 1, a: 2 } }), normalizeDeck({ ...deck('a'), cards: { a: 2, b: 1 } }))).toBe(true);
    expect(normalizeDeck({ ...deck('a'), format: 'casual' }).format).toBe('casual');
  });

  it('reads documents from the server and refuses broken ones', () => {
    expect(parseRemoteBody('deck:a', deck('a'), false)).toEqual(deck('a'));
    expect(parseRemoteBody('deck:a', deck('b'), false)).toBeUndefined();
    expect(parseRemoteBody('deck:a', { id: 'a' }, false)).toBeUndefined();
    expect(parseRemoteBody('deck:a', null, true)).toBeNull();
    expect(parseRemoteBody('collection', [own('OP01-001', 1)], false)).toEqual([own('OP01-001', 1)]);
    expect(parseRemoteBody('collection', [{ cardId: 'OP01-001' }], false)).toBeUndefined();
    expect(parseRemoteBody('settings', { marketplace: 'tcgplayer' }, false)).toEqual({ marketplace: 'tcgplayer', quickBuyOnlyMissing: false });
    expect(parseRemoteBody('settings', { marketplace: 3 }, false)).toBeUndefined();
    expect(parseRemoteBody('game:g', { ...game('g'), note: '  gg  ' }, false)).toEqual({ ...game('g'), note: 'gg' });
    expect(parseRemoteBody('game:g', game('h'), false)).toBeUndefined();
    expect(parseRemoteBody('game:g', { id: 'g' }, false)).toBeUndefined();
    expect(parseRemoteBody('game:g', null, true)).toBeNull();
    expect(parseRemoteBody('binder', { 'OP01-002': 'OP01-002_p1', 'OP01-001': 'OP01-001_p2', 'OP01-003': 'OP01-004_p1', 'OP01-005': 'OP01-005' }, false))
      .toEqual({ 'OP01-001': 'OP01-001_p2', 'OP01-002': 'OP01-002_p1' });
    expect(parseRemoteBody('binder', { 'OP01-001': 3 }, false)).toBeUndefined();
    expect(parseRemoteBody('binder', null, true)).toBeUndefined();
  });
});

describe('merging', () => {
  it('adds up both devices’ changes per card', () => {
    expect(mergeCollection([own('A', 2)], [own('A', 3), own('B', 1)], [own('A', 4)])).toEqual([own('A', 5), own('B', 1)]);
  });

  it('keeps removals from both devices', () => {
    expect(mergeCollection([own('A', 2), own('B', 1)], [own('A', 1), own('B', 1)], [own('A', 2)])).toEqual([own('A', 1)]);
    expect(mergeCollection([own('A', 1)], [], [])).toEqual([]);
  });

  it('keeps the larger count without a base, and the earliest date', () => {
    expect(mergeCollection(null, [own('A', 2, D2)], [own('A', 3, D3), own('B', 1)])).toEqual([own('A', 3, D2), own('B', 1)]);
  });

  it('lets the later deck win, the other device on a tie, and an edit beat a deletion', () => {
    expect(mergeDeck(deck('a', D2, {}, 'Mine'), deck('a', D1, {}, 'Theirs'))?.name).toBe('Mine');
    expect(mergeDeck(deck('a', D1, {}, 'Mine'), deck('a', D2, {}, 'Theirs'))?.name).toBe('Theirs');
    expect(mergeDeck(deck('a', D1, {}, 'Mine'), deck('a', D1, {}, 'Theirs'))?.name).toBe('Theirs');
    expect(mergeDeck(null, deck('a'))).toEqual(deck('a'));
    expect(mergeDeck(deck('a'), null)).toEqual(deck('a'));
    expect(mergeDeck(null, null)).toBeNull();
  });

  it('merges binder art per card: this device’s change, else the other device’s', () => {
    const base = { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' };
    // Here: OP01-001 changed. There: OP01-002 cleared, OP01-003 picked.
    expect(mergeBinderArt(base, { 'OP01-001': 'OP01-001_p2', 'OP01-002': 'OP01-002_p1' }, { 'OP01-001': 'OP01-001_p1', 'OP01-003': 'OP01-003_p1' }))
      .toEqual({ 'OP01-001': 'OP01-001_p2', 'OP01-003': 'OP01-003_p1' });
    // A pick cleared here stays cleared, even if the other device changed it.
    expect(mergeBinderArt({ 'OP01-001': 'OP01-001_p1' }, {}, { 'OP01-001': 'OP01-001_p2' })).toEqual({});
    // First sync: both devices' picks, the account's for a card both picked.
    expect(mergeBinderArt(null, { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' }, { 'OP01-001': 'OP01-001_p2' }))
      .toEqual({ 'OP01-001': 'OP01-001_p2', 'OP01-002': 'OP01-002_p1' });
  });

  it('lets a deleted game stay deleted', () => {
    expect(mergeGame(game('g'), game('g'))).toEqual(game('g'));
    expect(mergeGame(null, game('g'))).toBeNull();
    expect(mergeGame(game('g'), null)).toBeNull();
    expect(mergeGame(null, null)).toBeNull();
  });
});

describe('reconcile', () => {
  it('uploads what changed offline, and nothing else', () => {
    const before = data([own('A', 1)], [deck('a')]);
    const after = data([own('A', 2)], [deck('a')]);
    const r = reconcile(after, synced(before), []);
    expect(r.pushes).toEqual([{ id: 'collection', baseVersion: 1, body: [own('A', 2)], deleted: false }]);
    expect(r.data).toEqual(after);
    expect(reconcile(before, synced(before), []).pushes).toEqual([]);
  });

  it('uploads everything on a device that never synced', () => {
    const r = reconcile(data([own('A', 1)], [deck('a')]), {}, []);
    expect(r.pushes.map((p) => [p.id, p.baseVersion])).toEqual([['binder', 0], ['collection', 0], ['deck:a', 0], ['settings', 0]]);
  });

  it('takes the other device’s changes when this one has none', () => {
    const before = data([own('A', 1)], [deck('a')]);
    const r = reconcile(before, synced(before), [remote('collection', 2, [own('A', 1), own('B', 2)]), remote('deck:a', 2, deck('a', D2, { 'OP01-016': 2 }))]);
    expect(r.pushes).toEqual([]);
    expect(r.data.collection).toEqual([own('A', 1), own('B', 2)]);
    expect(r.data.decks).toEqual([deck('a', D2, { 'OP01-016': 2 })]);
    expect(r.docs.collection).toEqual({ version: 2, body: [own('A', 1), own('B', 2)] });
    expect(knownVersions(r.docs)).toEqual({ binder: 1, collection: 2, 'deck:a': 2, settings: 1 });
  });

  it('merges when both devices changed the collection, and uploads the merge', () => {
    const before = data([own('A', 1)]);
    const r = reconcile(data([own('A', 2)]), synced(before), [remote('collection', 2, [own('A', 1), own('B', 1)])]);
    expect(r.data.collection).toEqual([own('A', 2), own('B', 1)]);
    expect(r.pushes).toEqual([{ id: 'collection', baseVersion: 2, body: [own('A', 2), own('B', 1)], deleted: false }]);
  });

  it('deletes decks both ways', () => {
    const before = data([], [deck('a'), deck('b')]);
    const r = reconcile(data([], [deck('b')]), synced(before), [remote('deck:b', 2, null, true)]);
    expect(r.pushes).toEqual([{ id: 'deck:a', baseVersion: 1, body: null, deleted: true }]);
    expect(r.data.decks).toEqual([]);
    expect(r.docs['deck:b']).toEqual({ version: 2, body: null });
  });

  it('keeps a deck edited here that another device deleted', () => {
    const before = data([], [deck('a')]);
    const edited = deck('a', D2, { 'OP01-016': 1 });
    const r = reconcile(data([], [edited]), synced(before), [remote('deck:a', 2, null, true)]);
    expect(r.data.decks).toEqual([edited]);
    expect(r.pushes).toEqual([{ id: 'deck:a', baseVersion: 2, body: edited, deleted: false }]);
  });

  it('puts new decks from other devices first and keeps this device’s order', () => {
    const before = data([], [deck('b'), deck('a')]);
    const newer = { ...deck('c'), createdAt: D3 };
    const older = { ...deck('d'), createdAt: D2 };
    const r = reconcile(before, synced(before), [remote('deck:d', 1, older), remote('deck:c', 1, newer)]);
    expect(r.data.decks.map((d) => d.id)).toEqual(['c', 'd', 'b', 'a']);
  });

  it('replaces a document it can’t read with this device’s copy', () => {
    const before = data([own('A', 1)]);
    const r = reconcile(before, synced(before), [remote('collection', 2, 'garbage')]);
    expect(r.data.collection).toEqual([own('A', 1)]);
    expect(r.pushes).toEqual([{ id: 'collection', baseVersion: 2, body: [own('A', 1)], deleted: false }]);
  });

  it('keeps this device’s settings on a conflict, but takes the account’s on the first sync', () => {
    const mine = { marketplace: 'tcgplayer', quickBuyOnlyMissing: true };
    const theirs = { marketplace: 'cardmarket', quickBuyOnlyMissing: false };
    const withBase = reconcile(data([], [], mine), synced(data([], [], { marketplace: 'x', quickBuyOnlyMissing: false })), [remote('settings', 2, theirs)]);
    expect(withBase.data.settings).toEqual(mine);
    expect(reconcile(data([], [], mine), {}, [remote('settings', 1, theirs)]).data.settings).toEqual(theirs);
  });

  it('merges a first sync without losing anything', () => {
    const r = reconcile(data([own('A', 2)], [deck('a', D2)]), {}, [remote('collection', 3, [own('A', 1), own('B', 1)]), remote('deck:a', 1, deck('a', D1, {}, 'Old')), remote('deck:b', 1, deck('b'))]);
    expect(r.data.collection).toEqual([own('A', 2), own('B', 1)]);
    expect(r.data.decks.map((d) => [d.id, d.name])).toEqual([['b', 'Luffy'], ['a', 'Luffy']]);
    expect(r.pushes.map((p) => [p.id, p.baseVersion])).toEqual([['binder', 0], ['collection', 3], ['deck:a', 1], ['settings', 0]]);
  });

  it('uploads logged games and takes other devices’ games, newest first', () => {
    const before = data([], [], SETTINGS, [game('a')]);
    const r = reconcile(data([], [], SETTINGS, [game('b', '2026-12-02'), game('a')]), synced(before), [remote('game:c', 1, game('c', '2026-12-03'))]);
    expect(r.pushes).toEqual([{ id: 'game:b', baseVersion: 0, body: game('b', '2026-12-02'), deleted: false }]);
    expect(r.data.games.map((g) => g.id)).toEqual(['c', 'b', 'a']);
  });

  it('deletes games both ways, and a deletion wins', () => {
    const before = data([], [], SETTINGS, [game('a'), game('b')]);
    const r = reconcile(data([], [], SETTINGS, [game('b')]), synced(before), [remote('game:b', 2, null, true)]);
    expect(r.pushes).toEqual([{ id: 'game:a', baseVersion: 1, body: null, deleted: true }]);
    expect(r.data.games).toEqual([]);
    // A device that still has the game (even on its first sync) drops it.
    const first = reconcile(data([], [], SETTINGS, [game('a')]), {}, [remote('game:a', 2, null, true)]);
    expect(first.data.games).toEqual([]);
    expect(first.pushes.map((p) => p.id)).toEqual(['binder', 'collection', 'settings']);
  });

  it('keeps games whose ID the server can’t store on this device only', () => {
    const odd = game('not a uuid');
    const r = reconcile(data([], [], SETTINGS, [odd]), {}, []);
    expect(r.pushes.map((p) => p.id)).toEqual(['binder', 'collection', 'settings']);
    expect(r.data.games).toEqual([odd]);
  });

  it('uploads binder art picked here, takes the other device’s, and merges when both changed', () => {
    const before = data([], [], SETTINGS, [], { 'OP01-001': 'OP01-001_p1' });
    const picked = reconcile(data([], [], SETTINGS, [], { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' }), synced(before), []);
    expect(picked.pushes).toEqual([{ id: 'binder', baseVersion: 1, body: { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' }, deleted: false }]);

    const taken = reconcile(before, synced(before), [remote('binder', 2, { 'OP01-001': 'OP01-001_p2' })]);
    expect(taken.pushes).toEqual([]);
    expect(taken.data.binderArt).toEqual({ 'OP01-001': 'OP01-001_p2' });

    const both = reconcile(data([], [], SETTINGS, [], { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' }), synced(before), [remote('binder', 2, {})]);
    expect(both.data.binderArt).toEqual({ 'OP01-002': 'OP01-002_p1' });
    expect(both.pushes).toEqual([{ id: 'binder', baseVersion: 2, body: { 'OP01-002': 'OP01-002_p1' }, deleted: false }]);
  });

  it('ignores server documents it already has', () => {
    const before = data([own('A', 1)]);
    const r = reconcile(before, synced(before), [remote('collection', 1, [own('Z', 9)])]);
    expect(r.data.collection).toEqual([own('A', 1)]);
    expect(r.pushes).toEqual([]);
  });
});

describe('after an upload', () => {
  it('records written documents and hands back conflicts', () => {
    const pushes = [
      { id: 'collection', baseVersion: 1, body: [own('A', 2)], deleted: false },
      { id: 'deck:a', baseVersion: 1, body: deck('a'), deleted: false },
      { id: 'deck:b', baseVersion: 4, body: deck('b'), deleted: false },
    ];
    const docs = { collection: { version: 1, body: [] }, 'deck:a': { version: 1, body: deck('a', D1, {}) }, 'deck:b': { version: 4, body: deck('b') } };
    const conflict = remote('deck:a', 3, deck('a', D3));
    const r = applyPushResults(docs, pushes, [
      { id: 'collection', ok: true, version: 2 },
      { id: 'deck:a', ok: false, current: conflict },
      { id: 'deck:b', ok: false, current: null },
    ]);
    expect(r.docs.collection).toEqual({ version: 2, body: [own('A', 2)] });
    expect(r.docs['deck:a']).toEqual({ version: 1, body: deck('a', D1, {}) });
    expect(r.docs['deck:b']).toBeUndefined();
    expect(r.conflicts).toEqual([conflict]);
    expect(r.retry).toBe(true);
    expect(applyPushResults(docs, pushes.slice(0, 1), [{ id: 'collection', ok: true, version: 2 }]).retry).toBe(false);
  });
});

describe('cards this app doesn’t know', () => {
  it('keeps them instead of deleting them', () => {
    const known = (id: string) => !id.startsWith('OP99');
    const base = synced(data([own('A', 1), own('OP99-001', 2)], [{ ...deck('a', D1, { 'OP01-016': 4, 'OP99-002': 2 }), art: { 'OP99-002': 'OP99-002_p1' }, artCopies: { 'OP99-002_p2': 1 } }]));
    const local = toDocs(data([own('A', 3)], [deck('a', D2, { 'OP01-016': 3 })]));
    const kept = keepUnknownCards(local, base, known);
    expect(kept.collection).toEqual([own('A', 3), own('OP99-001', 2)]);
    expect(kept['deck:a']).toEqual({ ...deck('a', D2, { 'OP01-016': 3, 'OP99-002': 2 }), art: { 'OP99-002': 'OP99-002_p1' }, artCopies: { 'OP99-002_p2': 1 } });
    // Nothing to upload when the only difference is the unknown cards.
    const same = data([own('A', 1)], [deck('a', D1, { 'OP01-016': 4 })]);
    expect(reconcile({ ...same, decks: [{ ...same.decks[0], art: {}, artCopies: {} }] }, base, [], known).pushes).toEqual([]);
  });
});

describe('first sync', () => {
  it('asks only when both sides have data', () => {
    const account = [remote('collection', 1, [own('A', 1), own('B', 2)]), remote('deck:b', 1, deck('b')), remote('deck:c', 2, null, true)];
    expect(firstSyncPreview(data([]), account)).toBeNull();
    expect(firstSyncPreview(data([own('A', 1)]), [])).toBeNull();
    const preview = firstSyncPreview(data([own('A', 3)], [deck('a')]), account)!;
    expect(preview).toEqual({ device: { cards: 3, decks: 1, games: 0 }, account: { cards: 3, decks: 1, games: 0 }, merged: { cards: 5, decks: 2, games: 0 } });
    expect(firstSyncMessage(preview)).toBe(
      'This device has 3 cards and 1 deck; your account has 3 cards and 1 deck. They will be merged into 5 cards and 2 decks: '
      + 'nothing is deleted, and for cards in both the larger count is kept. A backup of this device’s data is saved first.',
    );
  });

  it('counts logged games as data, and names them when there are some', () => {
    const preview = firstSyncPreview(data([], [], SETTINGS, [game('a')]), [remote('game:b', 1, game('b'))])!;
    expect(preview).toEqual({ device: { cards: 0, decks: 0, games: 1 }, account: { cards: 0, decks: 0, games: 1 }, merged: { cards: 0, decks: 0, games: 2 } });
    expect(describeSummary(preview.merged)).toBe('0 cards, 0 decks and 2 logged games');
    expect(describeSummary({ cards: 1, decks: 1, games: 1 })).toBe('1 card, 1 deck and 1 logged game');
  });

  it('says when the last sync was', () => {
    const now = Date.UTC(2026, 11, 10, 12);
    expect(lastSyncedText(null, now)).toBe('Not synced yet');
    expect(lastSyncedText(now - 30_000, now)).toBe('Synced just now');
    expect(lastSyncedText(now - 5 * 60_000, now)).toBe('Synced 5 min ago');
    expect(lastSyncedText(now - 3 * 3_600_000, now)).toBe('Synced 3 h ago');
    expect(lastSyncedText(now - 2 * 86_400_000, now)).toBe('Synced 2 d ago');
  });
});
