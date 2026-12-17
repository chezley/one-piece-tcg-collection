// End to end: devices running the clients' sync loop (src/lib/sync.ts → runSync) against the real
// API (handleApi + worker/sync.ts) on an in-memory D1.
import { beforeEach, describe, expect, it } from 'vitest';
import { handleApi, type ApiDeps } from './api';
import { createSession } from './db';
import { fakeProvider, testDb } from './testing';
import { emptySyncState, runSync, toDocs, type SyncApi, type SyncData, type SyncState } from '../src/lib/sync';
import type { Deck, OwnedCard } from '../src/lib/types';

const ORIGIN = 'https://logposedeck.com';
let deps: ApiDeps;
let token: string;
let ip = 0;

beforeEach(async () => {
  const db = testDb();
  const now = Date.UTC(2026, 11, 10);
  deps = { db, providers: { google: fakeProvider('google') }, nativeApple: null, origin: ORIGIN, now: () => now };
  db.raw.prepare('INSERT INTO users (id, display_name, email, created_at) VALUES (?, ?, ?, ?)').run('u1', null, null, now);
  ({ token } = await createSession(db, 'u1', 'ios', now));
});

async function post<T>(path: string, body: unknown): Promise<T> {
  const res = await handleApi(new Request(ORIGIN + path, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', 'CF-Connecting-IP': `10.2.0.${++ip % 250}` },
    body: JSON.stringify(body),
  }), deps);
  if (!res.ok) throw new Error(`${path} ${res.status}`);
  // What goes over the wire: JSON only.
  return JSON.parse(await res.text()) as T;
}

const api: SyncApi = {
  pull: async (known) => (await post<{ docs: never[] }>('/api/sync/pull', { known })).docs,
  push: async (changes) => (await post<{ results: never[] }>('/api/sync/push', { changes })).results,
};

const own = (cardId: string, quantity: number): OwnedCard => ({ cardId, condition: 'Near Mint', quantity, dateAdded: '2026-12-01T10:00:00.000Z' });
const deck = (id: string, name: string, updatedAt = '2026-12-01T10:00:00.000Z'): Deck =>
  ({ id, name, leaderId: 'OP01-001', cards: { 'OP01-016': 4 }, createdAt: '2026-12-01T10:00:00.000Z', updatedAt });

class Device {
  state: SyncState = emptySyncState();
  backups = 0;
  constructor(public data: SyncData) {}
  sync(confirmed = false, through: SyncApi = api) {
    return runSync(through, {
      read: () => this.data,
      write: (d) => { this.data = d; },
      saveState: (s) => { this.state = s; },
      beforeFirstSync: () => { this.backups++; },
    }, this.state, 'u1', confirmed);
  }
  count(cardId: string) {
    return this.data.collection.filter((o) => o.cardId === cardId).reduce((n, o) => n + o.quantity, 0);
  }
}

const settings = { marketplace: 'cardmarket', quickBuyOnlyMissing: false };

describe('sync between devices', () => {
  it('merges a second device with data only after asking, and keeps a backup', async () => {
    const laptop = new Device({ collection: [own('A', 2)], decks: [deck('d1', 'Luffy')], games: [], settings, binderArt: {} });
    expect(await laptop.sync()).toEqual({ kind: 'synced' });
    expect(laptop.backups).toBe(1);

    const phone = new Device({ collection: [own('A', 1), own('B', 3)], decks: [deck('d2', 'Zoro')], games: [], settings: { marketplace: 'tcgplayer', quickBuyOnlyMissing: true }, binderArt: {} });
    const asked = await phone.sync();
    expect(asked).toEqual({ kind: 'confirm', preview: { device: { cards: 4, decks: 1, games: 0 }, account: { cards: 2, decks: 1, games: 0 }, merged: { cards: 5, decks: 2, games: 0 } } });
    expect(phone.data.collection).toEqual([own('A', 1), own('B', 3)]); // untouched until confirmed
    expect(await phone.sync(true)).toEqual({ kind: 'synced' });
    expect(phone.backups).toBe(1);
    expect(phone.count('A')).toBe(2);
    expect(phone.count('B')).toBe(3);
    expect(phone.data.decks.map((d) => d.id).sort()).toEqual(['d1', 'd2']);
    expect(phone.data.settings).toEqual(settings); // the account's settings win on a first sync

    await laptop.sync();
    expect(toDocs(laptop.data)).toEqual(toDocs(phone.data)); // same documents (each device keeps its own deck order)
  });

  it('a new device with no data just downloads', async () => {
    const laptop = new Device({ collection: [own('A', 2)], decks: [deck('d1', 'Luffy')], games: [], settings, binderArt: {} });
    await laptop.sync();
    const tablet = new Device({ collection: [], decks: [], games: [], settings: { marketplace: 'tcgplayer', quickBuyOnlyMissing: false }, binderArt: {} });
    expect(await tablet.sync()).toEqual({ kind: 'synced' });
    expect(tablet.backups).toBe(0);
    expect(tablet.data).toEqual(laptop.data);
  });

  it('loses no cards when two devices edit offline, and syncs deletions and deck edits', async () => {
    const laptop = new Device({ collection: [own('A', 2)], decks: [deck('d1', 'Luffy'), deck('d2', 'Zoro')], games: [], settings, binderArt: {} });
    await laptop.sync();
    const phone = new Device({ collection: [], decks: [], games: [], settings, binderArt: {} });
    await phone.sync();

    // Offline: the laptop adds 2 A and deletes Zoro; the phone adds 1 B, removes 1 A and renames Luffy later.
    laptop.data = { ...laptop.data, collection: [own('A', 4)], decks: laptop.data.decks.filter((d) => d.id !== 'd2') };
    phone.data = {
      ...phone.data,
      collection: [own('A', 1), own('B', 1)],
      decks: phone.data.decks.map((d) => (d.id === 'd1' ? { ...d, name: 'Luffy v2', updatedAt: '2026-12-05T10:00:00.000Z' } : d)),
    };
    await laptop.sync();
    await phone.sync();
    await laptop.sync();

    for (const device of [laptop, phone]) {
      expect(device.count('A')).toBe(3); // 2 + 2 − 1
      expect(device.count('B')).toBe(1);
      expect(device.data.decks.map((d) => [d.id, d.name])).toEqual([['d1', 'Luffy v2']]);
    }
    expect(toDocs(laptop.data)).toEqual(toDocs(phone.data)); // same documents (each device keeps its own deck order)
  });

  it('retries with the server’s copy when another device writes in between', async () => {
    const laptop = new Device({ collection: [own('A', 1)], decks: [], games: [], settings, binderArt: {} });
    await laptop.sync();
    const phone = new Device({ collection: [], decks: [], games: [], settings, binderArt: {} });
    await phone.sync();

    laptop.data = { ...laptop.data, collection: [own('A', 1), own('C', 1)] };
    phone.data = { ...phone.data, collection: [own('A', 1), own('B', 1)] };
    // The laptop uploads after the phone pulled and before the phone pushes.
    let raced = false;
    const racing: SyncApi = {
      pull: api.pull,
      push: async (changes) => {
        if (!raced) {
          raced = true;
          await laptop.sync();
        }
        return api.push(changes);
      },
    };
    await phone.sync(false, racing);
    await laptop.sync();
    for (const device of [laptop, phone]) {
      expect(['A', 'B', 'C'].map((c) => device.count(c))).toEqual([1, 1, 1]);
    }
  });

  it('syncs binder art picks between devices, merged per card', async () => {
    const laptop = new Device({ collection: [], decks: [], games: [], settings, binderArt: { 'OP01-001': 'OP01-001_p1' } });
    await laptop.sync();
    const phone = new Device({ collection: [], decks: [], games: [], settings, binderArt: {} });
    await phone.sync();
    expect(phone.data.binderArt).toEqual({ 'OP01-001': 'OP01-001_p1' });

    // Offline: the laptop picks OP01-002's alternate art; the phone clears OP01-001's.
    laptop.data = { ...laptop.data, binderArt: { 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002_p1' } };
    phone.data = { ...phone.data, binderArt: {} };
    await laptop.sync();
    await phone.sync();
    await laptop.sync();
    for (const device of [laptop, phone]) expect(device.data.binderArt).toEqual({ 'OP01-002': 'OP01-002_p1' });
  });

  it('uploads nothing when nothing changed', async () => {
    const laptop = new Device({ collection: [own('A', 1)], decks: [deck('d1', 'Luffy')], games: [], settings, binderArt: {} });
    await laptop.sync();
    let pushes = 0;
    await laptop.sync(false, { pull: api.pull, push: async (c) => { pushes++; return api.push(c); } });
    expect(pushes).toBe(0);
  });
});
