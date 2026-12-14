// Mirrored by OnePieceTCG/OnePieceTCGTests/MigrationTests.swift (same cases where
// the platforms store data the same way): change them together.
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
  SCHEMA_VERSION,
  SCHEMA_VERSION_KEY,
  USER_DATA_KEYS,
  loadAllUserData,
  migrate,
  readUserData,
  recoveryKeyPrefix,
  type KeyValueStorage,
} from './migrate';

/** The text the website stores today (format version 1): never change these fixtures. */
const fixture = (name: string) => readFileSync(new URL(`./fixtures/${name}`, import.meta.url), 'utf8');
const V1_COLLECTION = fixture('v1-collection.json');
const V1_DECKS = fixture('v1-decks.json');

class FakeStorage implements KeyValueStorage {
  items = new Map<string, string>();
  failWrites = false;
  constructor(initial: Record<string, string> = {}) {
    for (const [k, v] of Object.entries(initial)) this.items.set(k, v);
  }
  getItem(key: string) {
    return this.items.get(key) ?? null;
  }
  setItem(key: string, value: string) {
    if (this.failWrites) throw new DOMException('Quota exceeded', 'QuotaExceededError');
    this.items.set(key, value);
  }
  get length() {
    return this.items.size;
  }
  key(index: number) {
    return [...this.items.keys()][index] ?? null;
  }
  recoveryKeys(key: string) {
    return [...this.items.keys()].filter((k) => k.startsWith(recoveryKeyPrefix(key)));
  }
}

const NOW = new Date('2026-12-03T13:45:00.000Z');

describe('loadAllUserData', () => {
  it("loads today's saved data (unversioned v1) without losing anything", () => {
    const storage = new FakeStorage({ [USER_DATA_KEYS.collection]: V1_COLLECTION, [USER_DATA_KEYS.decks]: V1_DECKS });
    const data = loadAllUserData(storage, NOW);
    expect(data.collection.value).toEqual(JSON.parse(V1_COLLECTION));
    expect(data.decks.value).toEqual(JSON.parse(V1_DECKS));
    expect(data.collection.recovered).toBeNull();
    expect(data.decks.recovered).toBeNull();
    // Version 1 needs no rewrite: the stored text is untouched, only the version is recorded.
    expect(storage.getItem(USER_DATA_KEYS.collection)).toBe(V1_COLLECTION);
    expect(storage.getItem(USER_DATA_KEYS.decks)).toBe(V1_DECKS);
    expect(storage.getItem(SCHEMA_VERSION_KEY)).toBe(String(SCHEMA_VERSION));
  });

  it('loads versioned data the same way', () => {
    const storage = new FakeStorage({
      [USER_DATA_KEYS.collection]: V1_COLLECTION,
      [USER_DATA_KEYS.decks]: V1_DECKS,
      [SCHEMA_VERSION_KEY]: '1',
    });
    const data = loadAllUserData(storage, NOW);
    expect(data.collection.value).toEqual(JSON.parse(V1_COLLECTION));
    expect(data.decks.value).toEqual(JSON.parse(V1_DECKS));
  });

  it('starts empty on a first visit', () => {
    const storage = new FakeStorage();
    const data = loadAllUserData(storage, NOW);
    expect(data.collection).toEqual({ value: [], writable: true, recovered: null });
    expect(data.decks).toEqual({ value: [], writable: true, recovered: null });
  });

  it('keeps corrupt data aside instead of overwriting it, and reports it', () => {
    const corrupt = '[{"cardId":"OP01-001","condition":"Near Mi';
    const storage = new FakeStorage({ [USER_DATA_KEYS.collection]: corrupt, [USER_DATA_KEYS.decks]: V1_DECKS });
    const data = loadAllUserData(storage, NOW);

    expect(data.collection.value).toEqual([]);
    expect(data.collection.writable).toBe(true);
    expect(data.collection.recovered).toEqual({
      kind: 'collection',
      key: USER_DATA_KEYS.collection,
      recoveryKey: 'optcg.collection.v1.corrupt-2026-12-03T13-45-00-000Z',
      raw: corrupt,
    });
    expect(storage.getItem('optcg.collection.v1.corrupt-2026-12-03T13-45-00-000Z')).toBe(corrupt);
    expect(storage.getItem(USER_DATA_KEYS.collection)).toBe(corrupt);
    // The decks were fine and still load.
    expect(data.decks.value).toEqual(JSON.parse(V1_DECKS));
    // Nothing is marked as migrated while something couldn't be read.
    expect(storage.getItem(SCHEMA_VERSION_KEY)).toBeNull();
  });

  it('treats wrong-shaped data like corrupt data', () => {
    const decks = JSON.parse(V1_DECKS);
    decks[0].cards = null;
    const wrongShape = JSON.stringify(decks);
    for (const raw of [wrongShape, '{"cards":[]}', 'null', '42']) {
      const storage = new FakeStorage({ [USER_DATA_KEYS.decks]: raw });
      const data = loadAllUserData(storage, NOW);
      expect(data.decks.value, raw).toEqual([]);
      expect(data.decks.recovered?.raw, raw).toBe(raw);
      expect(storage.getItem(USER_DATA_KEYS.decks), raw).toBe(raw);
    }
  });

  it("doesn't copy the same bad data again on the next visit", () => {
    const storage = new FakeStorage({ [USER_DATA_KEYS.decks]: 'not json' });
    loadAllUserData(storage, NOW);
    const again = loadAllUserData(storage, new Date('2026-12-04T09:00:00.000Z'));
    expect(storage.recoveryKeys(USER_DATA_KEYS.decks)).toEqual(['optcg.decks.v1.corrupt-2026-12-03T13-45-00-000Z']);
    expect(again.decks.recovered?.recoveryKey).toBe('optcg.decks.v1.corrupt-2026-12-03T13-45-00-000Z');
  });

  it('keeps data from a newer version of the app instead of overwriting it', () => {
    const storage = new FakeStorage({ [USER_DATA_KEYS.collection]: V1_COLLECTION, [SCHEMA_VERSION_KEY]: '99' });
    const data = loadAllUserData(storage, NOW);
    expect(data.collection.value).toEqual([]);
    expect(data.collection.recovered?.raw).toBe(V1_COLLECTION);
    expect(storage.getItem(USER_DATA_KEYS.collection)).toBe(V1_COLLECTION);
    expect(storage.getItem(SCHEMA_VERSION_KEY)).toBe('99');
  });

  it('loads logged games, and keeps unreadable ones aside like the rest', () => {
    const game = { id: 'g1', date: '2026-12-01', leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: false, venue: 'locals', loggedAt: '2026-12-01T10:00:00.000Z' };
    const ok = loadAllUserData(new FakeStorage({ [USER_DATA_KEYS.games]: JSON.stringify([game]) }), NOW);
    expect(ok.games.value).toEqual([game]);
    // Saved before games existed: none, nothing to recover.
    expect(loadAllUserData(new FakeStorage({ [USER_DATA_KEYS.decks]: V1_DECKS }), NOW).games).toEqual({ value: [], writable: true, recovered: null });
    const bad = JSON.stringify([{ ...game, won: 'yes' }]);
    const storage = new FakeStorage({ [USER_DATA_KEYS.games]: bad });
    const data = loadAllUserData(storage, NOW);
    expect(data.games.value).toEqual([]);
    expect(data.games.recovered?.kind).toBe('games');
    expect(storage.getItem(USER_DATA_KEYS.games)).toBe(bad);
    expect(storage.recoveryKeys(USER_DATA_KEYS.games)).toHaveLength(1);
  });

  it('blocks saving when the bad data could not be copied aside', () => {
    const storage = new FakeStorage({ [USER_DATA_KEYS.collection]: 'not json' });
    storage.failWrites = true;
    const data = loadAllUserData(storage, NOW);
    expect(data.collection.writable).toBe(false);
    expect(data.collection.recovered?.recoveryKey).toBeNull();
    expect(data.collection.recovered?.raw).toBe('not json');
    expect(storage.getItem(USER_DATA_KEYS.collection)).toBe('not json');
  });
});

describe('migrate', () => {
  it('passes current-version data through unchanged', () => {
    const decks = JSON.parse(V1_DECKS);
    expect(migrate('decks', SCHEMA_VERSION, decks)).toBe(decks);
  });

  it('rejects unknown and newer versions', () => {
    for (const version of [0, -1, NaN, 1.5, SCHEMA_VERSION + 1]) {
      expect(() => migrate('collection', version, []), String(version)).toThrow();
    }
  });
});

describe('readUserData', () => {
  it('validates with the backup checks', () => {
    expect(readUserData('collection', 1, V1_COLLECTION)).toEqual(JSON.parse(V1_COLLECTION));
    // Entries the apps skip (no copies, unknown condition) are dropped, as on import.
    const skipped = JSON.stringify([...JSON.parse(V1_COLLECTION), { cardId: 'OP01-002', condition: 'Mint-ish', quantity: 1, dateAdded: 'x' }]);
    expect(readUserData('collection', 1, skipped)).toEqual(JSON.parse(V1_COLLECTION));
    expect(readUserData('collection', 1, '[{"cardId":1}]')).toBeNull();
    expect(readUserData('decks', 1, 'oops')).toBeNull();
  });
});
