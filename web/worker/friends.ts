// Friends and head-to-head scores (ticket #191): the server side of /api/friends/*.
// Schema: web/migrations/0004_friends.sql. Routes are called from api.ts (signed in only).
// Clients: web/src/state/friends.ts, OnePieceTCG/OnePieceTCG/Account/FriendsService.swift,
// android/app/src/main/java/com/chezley/onepiecetcg/data/account/FriendsClient.kt. The shared
// logic (codes, names, matching both players' logs) is web/src/lib/friends.ts and its ports.
//
// Privacy: a friend sees your name (the one you chose for Friends, never your sign-in name or
// email) and, of your logged games, only those you logged against them, without notes or decks.
// The games are read from the synced `game:<id>` documents (sync.ts), so a game counts for the
// friend once the device that logged it has synced.

import type { Db } from './db';

/** Friend codes: 8 characters without look-alikes (no 0/O, 1/I/L). Same as web/src/lib/friends.ts. */
export const CODE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
export const CODE_LENGTH = 8;
const CODE = new RegExp(`^[${CODE_ALPHABET}]{${CODE_LENGTH}}$`);
/** Longest name shown to friends. Same as MAX_FRIEND_NAME in web/src/lib/friends.ts. */
export const MAX_NAME_LENGTH = 30;
/** Most friends one player can have. */
export const MAX_FRIENDS = 200;

export class FriendsError extends Error {
  constructor(public code: 'bad_request' | 'not_found' | 'self' | 'already_friends' | 'too_many_friends', public status = 400) {
    super(code);
  }
}

interface ProfileRow { user_id: string; code: string; name: string | null; created_at: number }

/** A friend as the apps show them. `name` null: they haven't chosen one yet. */
export interface Friend { id: string; name: string | null; since: string }

/** One of a friend's games against you, as they logged it (their Leader, their result). */
export interface FriendGame { id: string; date: string; leaderId: string; opponentId: string; won: boolean; wentFirst: boolean; loggedAt: string }

export function newCode(): string {
  const n = CODE_ALPHABET.length;
  const limit = 256 - (256 % n); // rejection sampling keeps every character equally likely
  let code = '';
  while (code.length < CODE_LENGTH) {
    for (const b of crypto.getRandomValues(new Uint8Array(CODE_LENGTH))) {
      if (b < limit && code.length < CODE_LENGTH) code += CODE_ALPHABET[b % n];
    }
  }
  return code;
}

/** Spaces trimmed and squeezed, control characters dropped, cut to MAX_NAME_LENGTH; '' → null. */
export function cleanName(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  // eslint-disable-next-line no-control-regex
  const name = value.replace(/[\u0000-\u001f\u007f]/g, '').replace(/\s+/g, ' ').trim();
  return name ? Array.from(name).slice(0, MAX_NAME_LENGTH).join('').trim() : null;
}

/** The player's Friends profile, made on first use. */
export async function profile(db: Db, userId: string, now: number): Promise<ProfileRow> {
  const row = await db.prepare('SELECT * FROM friend_profiles WHERE user_id = ?').bind(userId).first<ProfileRow>();
  if (row) return row;
  for (let i = 0; i < 5; i++) {
    const code = newCode();
    const made = await db.prepare('INSERT INTO friend_profiles (user_id, code, name, created_at) VALUES (?, ?, NULL, ?) ON CONFLICT DO NOTHING RETURNING *')
      .bind(userId, code, now).first<ProfileRow>();
    if (made) return made;
    const again = await db.prepare('SELECT * FROM friend_profiles WHERE user_id = ?').bind(userId).first<ProfileRow>();
    if (again) return again; // made by a parallel request
  }
  throw new Error('could not make a friend code');
}

export async function listFriends(db: Db, userId: string): Promise<Friend[]> {
  const rows = (await db.prepare(
    `SELECT f.friend_id AS id, p.name AS name, f.created_at AS created_at FROM friendships f
     LEFT JOIN friend_profiles p ON p.user_id = f.friend_id WHERE f.user_id = ? ORDER BY f.created_at, f.friend_id`,
  ).bind(userId).all<{ id: string; name: string | null; created_at: number }>()).results;
  return rows.map((r) => ({ id: r.id, name: r.name, since: new Date(r.created_at).toISOString() }));
}

export async function overview(db: Db, userId: string, now: number) {
  const me = await profile(db, userId, now);
  return { code: me.code, name: me.name, friends: await listFriends(db, userId) };
}

/** Adds the player whose code this is, both ways. */
export async function addFriend(db: Db, userId: string, rawCode: unknown, now: number): Promise<Friend> {
  const code = typeof rawCode === 'string' ? rawCode.toUpperCase().replace(/[\s-]/g, '') : '';
  if (!CODE.test(code)) throw new FriendsError('not_found', 404);
  const other = await db.prepare('SELECT * FROM friend_profiles WHERE code = ?').bind(code).first<ProfileRow>();
  if (!other) throw new FriendsError('not_found', 404);
  if (other.user_id === userId) throw new FriendsError('self');
  const exists = await db.prepare('SELECT 1 AS x FROM friendships WHERE user_id = ? AND friend_id = ?').bind(userId, other.user_id).first();
  if (exists) throw new FriendsError('already_friends', 409);
  for (const id of [userId, other.user_id]) {
    const n = await db.prepare('SELECT COUNT(*) AS n FROM friendships WHERE user_id = ?').bind(id).first<{ n: number }>();
    if ((n?.n ?? 0) >= MAX_FRIENDS) throw new FriendsError('too_many_friends', 409);
  }
  await profile(db, userId, now);
  await db.batch([
    db.prepare('INSERT INTO friendships (user_id, friend_id, created_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING').bind(userId, other.user_id, now),
    db.prepare('INSERT INTO friendships (user_id, friend_id, created_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING').bind(other.user_id, userId, now),
  ]);
  return { id: other.user_id, name: other.name, since: new Date(now).toISOString() };
}

/** Removes a friend, both ways. */
export async function removeFriend(db: Db, userId: string, friendId: string) {
  const exists = await db.prepare('SELECT 1 AS x FROM friendships WHERE user_id = ? AND friend_id = ?').bind(userId, friendId).first();
  if (!exists) throw new FriendsError('not_found', 404);
  await db.batch([
    db.prepare('DELETE FROM friendships WHERE user_id = ? AND friend_id = ?').bind(userId, friendId),
    db.prepare('DELETE FROM friendships WHERE user_id = ? AND friend_id = ?').bind(friendId, userId),
  ]);
}

export async function setName(db: Db, userId: string, value: unknown, now: number) {
  if (value !== null && typeof value !== 'string') throw new FriendsError('bad_request');
  await profile(db, userId, now);
  const name = cleanName(value);
  await db.prepare('UPDATE friend_profiles SET name = ? WHERE user_id = ?').bind(name, userId).run();
  return { name };
}

/** A new code: the old one (and invite links with it) stops working. Friends stay. */
export async function newFriendCode(db: Db, userId: string, now: number) {
  await profile(db, userId, now);
  for (let i = 0; i < 5; i++) {
    const code = newCode();
    const taken = await db.prepare('SELECT 1 AS x FROM friend_profiles WHERE code = ?').bind(code).first();
    if (taken) continue;
    await db.prepare('UPDATE friend_profiles SET code = ? WHERE user_id = ?').bind(code, userId).run();
    return { code };
  }
  throw new Error('could not make a friend code');
}

const isGame = (g: Record<string, unknown>) =>
  typeof g.id === 'string' && typeof g.date === 'string' && typeof g.leaderId === 'string' && typeof g.opponentId === 'string' &&
  typeof g.won === 'boolean' && typeof g.wentFirst === 'boolean' && typeof g.loggedAt === 'string';

/** The friend's synced games logged against `userId`, only the fields head-to-head needs. */
export async function friendGames(db: Db, userId: string, friendId: string): Promise<{ games: FriendGame[] }> {
  const friends = await db.prepare('SELECT 1 AS x FROM friendships WHERE user_id = ? AND friend_id = ?').bind(userId, friendId).first();
  if (!friends) throw new FriendsError('not_found', 404);
  const rows = (await db.prepare(
    `SELECT body FROM sync_docs WHERE user_id = ? AND deleted = 0 AND doc_id LIKE 'game:%' AND json_extract(body, '$.friendId') = ?`,
  ).bind(friendId, userId).all<{ body: string }>()).results;
  const games: FriendGame[] = [];
  for (const r of rows) {
    let g: Record<string, unknown>;
    try {
      g = JSON.parse(r.body) as Record<string, unknown>;
    } catch {
      continue;
    }
    if (!g || typeof g !== 'object' || !isGame(g)) continue;
    games.push({
      id: g.id as string, date: g.date as string, leaderId: g.leaderId as string, opponentId: g.opponentId as string,
      won: g.won as boolean, wentFirst: g.wentFirst as boolean, loggedAt: g.loggedAt as string,
    });
  }
  return { games };
}

/** For the account data export (GDPR). */
export async function exportFriends(db: Db, userId: string) {
  const me = await db.prepare('SELECT * FROM friend_profiles WHERE user_id = ?').bind(userId).first<ProfileRow>();
  return {
    code: me?.code ?? null,
    name: me?.name ?? null,
    friends: (await listFriends(db, userId)).map((f) => ({ id: f.id, since: f.since })),
  };
}

/** Statements that remove a player from Friends (account deletion). */
export function deleteFriendsStatements(db: Db, userId: string) {
  return [
    db.prepare('DELETE FROM friendships WHERE user_id = ? OR friend_id = ?').bind(userId, userId),
    db.prepare('DELETE FROM friend_profiles WHERE user_id = ?').bind(userId),
  ];
}
