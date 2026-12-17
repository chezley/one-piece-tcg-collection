import { beforeEach, describe, expect, it } from 'vitest';
import { handleApi, type ApiDeps } from './api';
import { createSession, deleteUser, exportUser } from './db';
import { MAX_CHANGES, parseChanges } from './sync';
import { fakeProvider, testDb } from './testing';

const ORIGIN = 'https://logposedeck.com';
let db: ReturnType<typeof testDb>;
let deps: ApiDeps;
let now: number;
let token: string;
let ip = 0;

beforeEach(async () => {
  db = testDb();
  now = Date.UTC(2026, 11, 10);
  deps = { db, providers: { google: fakeProvider('google') }, nativeApple: null, origin: ORIGIN, now: () => now };
  db.raw.prepare('INSERT INTO users (id, display_name, email, created_at) VALUES (?, ?, ?, ?)').run('u1', null, null, now);
  db.raw.prepare('INSERT INTO users (id, display_name, email, created_at) VALUES (?, ?, ?, ?)').run('u2', null, null, now);
  ({ token } = await createSession(db, 'u1', 'ios', now));
});

function call(path: string, body: unknown, opts: { bearer?: string | null; cookie?: string; origin?: string } = {}) {
  const headers = new Headers({ 'CF-Connecting-IP': `10.1.0.${++ip % 250}`, 'Content-Type': 'application/json' });
  const bearer = opts.bearer === undefined ? token : opts.bearer;
  if (bearer) headers.set('Authorization', `Bearer ${bearer}`);
  if (opts.cookie) headers.set('Cookie', opts.cookie);
  if (opts.origin) headers.set('Origin', opts.origin);
  return handleApi(new Request(ORIGIN + path, { method: 'POST', headers, body: JSON.stringify(body) }), deps);
}

const pull = async (known: Record<string, number> = {}, bearer?: string) => (await call('/api/sync/pull', { known }, { bearer })).json();
const push = async (changes: unknown[], bearer?: string) => (await call('/api/sync/push', { changes }, { bearer })).json();

describe('sync API', () => {
  it('needs a session', async () => {
    expect((await call('/api/sync/pull', { known: {} }, { bearer: null })).status).toBe(401);
    expect((await call('/api/sync/push', { changes: [] }, { bearer: 'nope' })).status).toBe(401);
  });

  it('refuses cookie writes from other sites (CSRF)', async () => {
    const { token: web } = await createSession(db, 'u1', 'web', now);
    const res = await call('/api/sync/push', { changes: [] }, { bearer: null, cookie: `__Host-lpd_session=${web}`, origin: 'https://evil.example' });
    expect(res.status).toBe(403);
    const ok = await call('/api/sync/push', { changes: [] }, { bearer: null, cookie: `__Host-lpd_session=${web}`, origin: ORIGIN });
    expect(ok.status).toBe(200);
  });

  it('creates documents, then returns only what a device does not have', async () => {
    const res = await push([
      { id: 'collection', baseVersion: 0, body: [{ cardId: 'OP01-001', condition: 'Near Mint', quantity: 2, dateAdded: 'x' }] },
      { id: 'deck:abc', baseVersion: 0, body: { id: 'abc', name: 'Luffy' } },
    ]);
    expect(res.results).toEqual([{ id: 'collection', ok: true, version: 1 }, { id: 'deck:abc', ok: true, version: 1 }]);

    const all = await pull();
    expect(all.docs.map((d: { id: string }) => d.id).sort()).toEqual(['collection', 'deck:abc']);
    expect(all.docs.find((d: { id: string }) => d.id === 'deck:abc')).toMatchObject({ version: 1, body: { id: 'abc', name: 'Luffy' }, deleted: false });

    expect((await pull({ collection: 1, 'deck:abc': 1 })).docs).toEqual([]);
    expect((await pull({ collection: 1 })).docs.map((d: { id: string }) => d.id)).toEqual(['deck:abc']);
  });

  it('writes only on the current version, and returns the server copy otherwise', async () => {
    await push([{ id: 'settings', baseVersion: 0, body: { marketplace: 'cardmarket' } }]);
    expect((await push([{ id: 'settings', baseVersion: 1, body: { marketplace: 'tcgplayer' } }])).results[0]).toEqual({ id: 'settings', ok: true, version: 2 });
    // A second device still on version 1 loses and gets version 2 back to merge with.
    const stale = await push([{ id: 'settings', baseVersion: 1, body: { marketplace: 'cardmarket' } }]);
    expect(stale.results[0]).toMatchObject({ id: 'settings', ok: false, current: { version: 2, body: { marketplace: 'tcgplayer' } } });
    // Creating a document that already exists is a conflict too.
    expect((await push([{ id: 'settings', baseVersion: 0, body: { marketplace: 'cardmarket' } }])).results[0].ok).toBe(false);
    // Updating one that doesn't exist: no current copy.
    expect((await push([{ id: 'deck:gone', baseVersion: 3, body: { id: 'gone' } }])).results[0]).toEqual({ id: 'deck:gone', ok: false, current: null });
  });

  it('keeps deleted decks as tombstones', async () => {
    await push([{ id: 'deck:abc', baseVersion: 0, body: { id: 'abc' } }]);
    expect((await push([{ id: 'deck:abc', baseVersion: 1, deleted: true }])).results[0]).toEqual({ id: 'deck:abc', ok: true, version: 2 });
    expect((await pull({ 'deck:abc': 1 })).docs).toEqual([{ id: 'deck:abc', version: 2, body: null, deleted: true, updatedAt: now }]);
  });

  it('keeps accounts apart', async () => {
    await push([{ id: 'collection', baseVersion: 0, body: [] }]);
    const { token: other } = await createSession(db, 'u2', 'ios', now);
    expect((await pull({}, other)).docs).toEqual([]);
    expect((await push([{ id: 'collection', baseVersion: 0, body: [{ cardId: 'X' }] }], other)).results[0].ok).toBe(true);
  });

  it('stores logged games and their deletions', async () => {
    expect((await push([{ id: 'game:g1', baseVersion: 0, body: { id: 'g1' } }])).results[0]).toEqual({ id: 'game:g1', ok: true, version: 1 });
    expect((await push([{ id: 'game:g1', baseVersion: 1, deleted: true }])).results[0]).toEqual({ id: 'game:g1', ok: true, version: 2 });
    expect((await pull({ 'game:g1': 1 })).docs).toEqual([{ id: 'game:g1', version: 2, body: null, deleted: true, updatedAt: now }]);
  });

  it('stores the binder art, and refuses only its deletion by an app that does not know it', async () => {
    expect((await push([{ id: 'binder', baseVersion: 0, body: { 'OP01-001': 'OP01-001_p1' } }])).results[0]).toEqual({ id: 'binder', ok: true, version: 1 });
    // An older app sends a deletion; that change alone is refused with the server's copy, the rest is written.
    const res = await push([
      { id: 'binder', baseVersion: 1, deleted: true },
      { id: 'collection', baseVersion: 0, body: [] },
    ]);
    expect(res.results).toEqual([
      { id: 'binder', ok: false, current: { id: 'binder', version: 1, body: { 'OP01-001': 'OP01-001_p1' }, deleted: false, updatedAt: now } },
      { id: 'collection', ok: true, version: 1 },
    ]);
    expect((await pull({ collection: 1 })).docs.map((d: { id: string }) => d.id)).toEqual(['binder']);
  });

  it('rejects malformed changes', async () => {
    const bad = [
      [{ id: 'other', baseVersion: 0, body: {} }],
      [{ id: 'deck:a/b', baseVersion: 0, body: {} }],
      [{ id: 'game:a b', baseVersion: 0, body: {} }],
      [{ id: 'match:a', baseVersion: 0, body: {} }],
      [{ id: 'collection', baseVersion: -1, body: [] }],
      [{ id: 'collection', baseVersion: 1.5, body: [] }],
      [{ id: 'collection', baseVersion: 1, deleted: true }],
      [{ id: 'settings', baseVersion: 1, deleted: true }],
      [{ id: 'binder', baseVersion: 0, body: 'text' }],
      [{ id: 'deck:a', baseVersion: 0, body: 'text' }],
      [{ id: 'deck:a', baseVersion: 0 }],
      [{ id: 'deck:a', baseVersion: 0, body: {} }, { id: 'deck:a', baseVersion: 0, body: {} }],
    ];
    for (const changes of bad) expect((await call('/api/sync/push', { changes })).status, JSON.stringify(changes)).toBe(400);
    expect(() => parseChanges({ changes: Array.from({ length: MAX_CHANGES + 1 }, (_, i) => ({ id: `deck:${i}`, baseVersion: 0, body: {} })) })).toThrow();
  });

  it('refuses documents that are too large', async () => {
    const res = await call('/api/sync/push', { changes: [{ id: 'collection', baseVersion: 0, body: ['x'.repeat(1_600_000)] }] });
    expect(res.status).toBe(413);
  });

  it('is part of the account export and is deleted with the account', async () => {
    await push([{ id: 'deck:abc', baseVersion: 0, body: { id: 'abc', name: 'Luffy' } }]);
    const exported = await exportUser(db, 'u1', now);
    expect(exported.syncedData).toEqual([{ id: 'deck:abc', version: 1, body: { id: 'abc', name: 'Luffy' }, deleted: false, updatedAt: new Date(now).toISOString() }]);
    await deleteUser(db, 'u1');
    expect(db.raw.prepare('SELECT COUNT(*) AS n FROM sync_docs').get()).toEqual({ n: 0 });
  });
});
