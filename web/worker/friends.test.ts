import { beforeEach, describe, expect, it } from 'vitest';
import { handleApi, type ApiDeps } from './api';
import { createSession, deleteUser, exportUser } from './db';
import { CODE_ALPHABET, CODE_LENGTH, MAX_NAME_LENGTH, cleanName, newCode } from './friends';
import { testDb } from './testing';

const ORIGIN = 'https://logposedeck.com';
let db: ReturnType<typeof testDb>;
let deps: ApiDeps;
let ip = 0;
const now = Date.UTC(2026, 11, 15);

beforeEach(() => {
  db = testDb();
  deps = { db, providers: { google: {} as never }, nativeApple: null, origin: ORIGIN, now: () => now };
  ip++;
});

async function user(id: string) {
  db.raw.prepare('INSERT INTO users (id, display_name, email, created_at) VALUES (?, ?, ?, ?)').run(id, `Real ${id}`, `${id}@mail.test`, now);
  return (await createSession(db, id, 'ios', now)).token;
}

async function call(token: string, path: string, method = 'GET', body?: unknown) {
  const headers = new Headers({ Authorization: `Bearer ${token}`, 'CF-Connecting-IP': `10.1.0.${ip}` });
  if (body !== undefined) headers.set('Content-Type', 'application/json');
  const res = await handleApi(new Request(ORIGIN + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) }), deps);
  return { status: res.status, body: await res.json() as Record<string, any> };
}

function syncGame(userId: string, id: string, game: Record<string, unknown>, deleted = false) {
  db.raw.prepare('INSERT INTO sync_docs (user_id, doc_id, version, body, deleted, updated_at) VALUES (?, ?, 1, ?, ?, ?)')
    .run(userId, `game:${id}`, deleted ? null : JSON.stringify({ id, ...game }), deleted ? 1 : 0, now);
}

const game = {
  date: '2026-12-14', leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: false,
  venue: 'locals', note: 'secret note', deckId: 'deck-1', loggedAt: '2026-12-14T10:00:00.000Z',
};

describe('friend codes', () => {
  it('makes codes from the alphabet', () => {
    for (let i = 0; i < 50; i++) expect(newCode()).toMatch(new RegExp(`^[${CODE_ALPHABET}]{${CODE_LENGTH}}$`));
  });

  it('cleans names', () => {
    expect(cleanName('  Nami \n the  navigator ')).toBe('Nami the navigator');
    expect(cleanName('   ')).toBeNull();
    expect(cleanName(5)).toBeNull();
    expect(cleanName('x'.repeat(50))).toHaveLength(MAX_NAME_LENGTH);
  });
});

describe('/api/friends', () => {
  it('needs a session', async () => {
    const res = await handleApi(new Request(`${ORIGIN}/api/friends`), deps);
    expect(res.status).toBe(401);
  });

  it('gives each player a code and no name to start with', async () => {
    const a = await user('a');
    const first = await call(a, '/api/friends');
    expect(first.status).toBe(200);
    expect(first.body.code).toMatch(/^[A-Z2-9]{8}$/);
    expect(first.body.name).toBeNull();
    expect(first.body.friends).toEqual([]);
    expect((await call(a, '/api/friends')).body.code).toBe(first.body.code);
  });

  it('adds a friend by code, both ways, showing only the chosen name', async () => {
    const a = await user('a');
    const b = await user('b');
    const codeB = (await call(b, '/api/friends')).body.code as string;
    await call(b, '/api/friends/name', 'PUT', { name: '  Zoro ' });
    const added = await call(a, '/api/friends', 'POST', { code: `${codeB.slice(0, 4).toLowerCase()}-${codeB.slice(4)}` });
    expect(added.status).toBe(200);
    expect(added.body.friend).toEqual({ id: 'b', name: 'Zoro', since: new Date(now).toISOString() });
    expect((await call(a, '/api/friends')).body.friends).toEqual([{ id: 'b', name: 'Zoro', since: new Date(now).toISOString() }]);
    expect((await call(b, '/api/friends')).body.friends).toEqual([{ id: 'a', name: null, since: new Date(now).toISOString() }]);
    expect(JSON.stringify((await call(a, '/api/friends')).body)).not.toContain('Real b');
  });

  it('refuses unknown codes, your own code and adding twice', async () => {
    const a = await user('a');
    const b = await user('b');
    const codeA = (await call(a, '/api/friends')).body.code;
    const codeB = (await call(b, '/api/friends')).body.code;
    expect(await call(a, '/api/friends', 'POST', { code: 'AAAAAAAA' })).toEqual({ status: 404, body: { error: 'not_found' } });
    expect(await call(a, '/api/friends', 'POST', { code: 'nope' })).toEqual({ status: 404, body: { error: 'not_found' } });
    expect(await call(a, '/api/friends', 'POST', { code: codeA })).toEqual({ status: 400, body: { error: 'self' } });
    await call(a, '/api/friends', 'POST', { code: codeB });
    expect(await call(a, '/api/friends', 'POST', { code: codeB })).toEqual({ status: 409, body: { error: 'already_friends' } });
    expect(await call(b, '/api/friends', 'POST', { code: codeA })).toEqual({ status: 409, body: { error: 'already_friends' } });
  });

  it('a new code stops the old one working and keeps friends', async () => {
    const a = await user('a');
    const b = await user('b');
    const c = await user('c');
    const old = (await call(a, '/api/friends')).body.code;
    await call(b, '/api/friends', 'POST', { code: old });
    const next = await call(a, '/api/friends/code', 'POST');
    expect(next.body.code).not.toBe(old);
    expect((await call(c, '/api/friends', 'POST', { code: old })).status).toBe(404);
    expect((await call(c, '/api/friends', 'POST', { code: next.body.code })).status).toBe(200);
    expect((await call(a, '/api/friends')).body.friends.map((f: { id: string }) => f.id)).toEqual(['b', 'c']);
  });

  it('removing a friend removes both ways', async () => {
    const a = await user('a');
    const b = await user('b');
    await call(a, '/api/friends', 'POST', { code: (await call(b, '/api/friends')).body.code });
    expect((await call(b, '/api/friends/a', 'DELETE')).body).toEqual({ ok: true });
    expect((await call(a, '/api/friends')).body.friends).toEqual([]);
    expect((await call(b, '/api/friends')).body.friends).toEqual([]);
    expect((await call(b, '/api/friends/a', 'DELETE')).status).toBe(404);
  });

  it('shows a friend only their synced games against you, without notes or decks', async () => {
    const a = await user('a');
    const b = await user('b');
    await call(a, '/api/friends', 'POST', { code: (await call(b, '/api/friends')).body.code });
    syncGame('b', 'g1', { ...game, friendId: 'a' });
    syncGame('b', 'g2', { ...game, friendId: 'c' });
    syncGame('b', 'g3', { ...game });
    syncGame('b', 'g4', {}, true);
    const res = await call(a, '/api/friends/b/games');
    expect(res.status).toBe(200);
    expect(res.body.games).toEqual([{
      id: 'g1', date: '2026-12-14', leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: false, loggedAt: '2026-12-14T10:00:00.000Z',
    }]);
  });

  it('refuses games of a player who is not your friend', async () => {
    const a = await user('a');
    await user('b');
    syncGame('b', 'g1', { ...game, friendId: 'a' });
    expect((await call(a, '/api/friends/b/games')).status).toBe(404);
  });

  it('account deletion removes the player from Friends; export lists them', async () => {
    const a = await user('a');
    const b = await user('b');
    await call(a, '/api/friends/name', 'PUT', { name: 'Luffy' });
    await call(a, '/api/friends', 'POST', { code: (await call(b, '/api/friends')).body.code });
    const exported = await exportUser(db, 'a', now);
    expect(exported.friends).toEqual({ code: expect.any(String), name: 'Luffy', friends: [{ id: 'b', since: new Date(now).toISOString() }] });
    await deleteUser(db, 'a');
    expect((await call(b, '/api/friends')).body.friends).toEqual([]);
    expect(db.raw.prepare('SELECT COUNT(*) AS n FROM friend_profiles WHERE user_id = ?').get('a')).toEqual({ n: 0 });
  });
});
