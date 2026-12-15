// D1 queries for accounts. Schema: web/migrations/0001_accounts.sql.
// Only the parts of D1's API used here are typed, so tests can run on node:sqlite (worker/testing.ts).

import { randomToken, sha256Hex } from './crypto';
import { exportDocs } from './sync';
import { deleteFriendsStatements, exportFriends } from './friends';

export interface Stmt {
  bind(...values: unknown[]): Stmt;
  first<T = Record<string, unknown>>(): Promise<T | null>;
  all<T = Record<string, unknown>>(): Promise<{ results: T[] }>;
  run(): Promise<unknown>;
}
export interface Db {
  prepare(sql: string): Stmt;
  batch(statements: Stmt[]): Promise<unknown[]>;
}

export type Provider = 'apple' | 'google' | 'discord';
export type Platform = 'web' | 'ios';

/** What a provider tells us about the person who signed in. */
export interface ProviderIdentity {
  provider: Provider;
  subject: string;
  email?: string | null;
  emailVerified: boolean;
  name?: string | null;
}

export interface UserRow { id: string; display_name: string | null; email: string | null; created_at: number }
export interface IdentityRow {
  user_id: string; provider: Provider; provider_user_id: string;
  email: string | null; email_verified: number; created_at: number;
}
export interface SessionRow { user_id: string; token_hash: string; platform: Platform; created_at: number; expires_at: number }
export interface OAuthState {
  state: string; provider: Provider; binder_hash: string; code_verifier: string | null; nonce: string | null;
  platform: Platform; challenge: string | null; link_user_id: string | null; expires_at: number;
}

const DAY = 24 * 60 * 60 * 1000;
/** Sessions last 30 days and slide: using one in its last 15 days extends it to 30 again. */
export const SESSION_TTL = 30 * DAY;
export const SESSION_REFRESH_AFTER = 15 * DAY;
export const STATE_TTL = 10 * 60 * 1000;
export const LOGIN_CODE_TTL = 2 * 60 * 1000;
export const LINK_TICKET_TTL = 10 * 60 * 1000;

export class AccountError extends Error {
  constructor(public code: 'identity_in_use' | 'last_identity' | 'not_found', public status = 409) {
    super(code);
  }
}

// ---- Users and identities --------------------------------------------------------------------

/**
 * The user an identity signs in as, creating or linking as needed:
 * 1. a known identity signs in as its user (and refreshes its email and name);
 * 2. when linking (`linkUserId`), a new identity is added to that user;
 * 3. a new identity whose provider vouches for its email joins the user who already has a
 *    sign-in method with that same verified email (automatic account linking);
 * 4. otherwise a new user is created.
 */
export async function resolveUser(db: Db, id: ProviderIdentity, now: number, linkUserId?: string | null): Promise<{ userId: string; created: boolean; linked: boolean }> {
  const email = id.email?.trim().toLowerCase() || null;
  const verified = id.emailVerified && !!email ? 1 : 0;
  const existing = await db.prepare('SELECT * FROM identities WHERE provider = ? AND provider_user_id = ?')
    .bind(id.provider, id.subject).first<IdentityRow>();
  if (existing) {
    if (linkUserId && existing.user_id !== linkUserId) throw new AccountError('identity_in_use');
    await db.prepare('UPDATE identities SET email = COALESCE(?, email), email_verified = CASE WHEN ? IS NULL THEN email_verified ELSE ? END WHERE provider = ? AND provider_user_id = ?')
      .bind(email, email, verified, id.provider, id.subject).run();
    if (id.name) await db.prepare('UPDATE users SET display_name = COALESCE(display_name, ?) WHERE id = ?').bind(id.name, existing.user_id).run();
    return { userId: existing.user_id, created: false, linked: false };
  }

  let userId = linkUserId ?? null;
  if (userId) {
    const taken = await db.prepare('SELECT 1 AS x FROM identities WHERE user_id = ? AND provider = ?').bind(userId, id.provider).first();
    if (taken) throw new AccountError('identity_in_use');
  } else if (verified) {
    const match = await db.prepare('SELECT user_id FROM identities WHERE email = ? AND email_verified = 1 ORDER BY created_at, rowid LIMIT 1')
      .bind(email).first<{ user_id: string }>();
    userId = match?.user_id ?? null;
    if (userId) {
      const taken = await db.prepare('SELECT 1 AS x FROM identities WHERE user_id = ? AND provider = ?').bind(userId, id.provider).first();
      if (taken) userId = null; // that user already has another account of this provider: keep them apart
    }
  }

  const created = !userId;
  const statements: Stmt[] = [];
  if (!userId) {
    userId = randomToken(16);
    statements.push(db.prepare('INSERT INTO users (id, display_name, email, created_at) VALUES (?, ?, ?, ?)')
      .bind(userId, id.name ?? null, email, now));
  } else {
    statements.push(db.prepare('UPDATE users SET display_name = COALESCE(display_name, ?), email = COALESCE(email, ?) WHERE id = ?')
      .bind(id.name ?? null, email, userId));
  }
  statements.push(db.prepare('INSERT INTO identities (user_id, provider, provider_user_id, email, email_verified, created_at) VALUES (?, ?, ?, ?, ?, ?)')
    .bind(userId, id.provider, id.subject, email, verified, now));
  await db.batch(statements);
  return { userId, created, linked: !created };
}

export async function getUser(db: Db, userId: string) {
  return db.prepare('SELECT * FROM users WHERE id = ?').bind(userId).first<UserRow>();
}

export async function listIdentities(db: Db, userId: string) {
  return (await db.prepare('SELECT * FROM identities WHERE user_id = ? ORDER BY created_at, rowid').bind(userId).all<IdentityRow>()).results;
}

/** Removes one sign-in method. Never the last one: the account would be unreachable. */
export async function unlinkIdentity(db: Db, userId: string, provider: Provider) {
  const identities = await listIdentities(db, userId);
  if (!identities.some((i) => i.provider === provider)) throw new AccountError('not_found', 404);
  if (identities.length <= 1) throw new AccountError('last_identity');
  await db.prepare('DELETE FROM identities WHERE user_id = ? AND provider = ?').bind(userId, provider).run();
  // Keep the account email in step with the remaining methods.
  const rest = identities.filter((i) => i.provider !== provider);
  const user = await getUser(db, userId);
  if (user?.email && !rest.some((i) => i.email === user.email)) {
    await db.prepare('UPDATE users SET email = ? WHERE id = ?').bind(rest.find((i) => i.email)?.email ?? null, userId).run();
  }
}

/** Deletes the account and everything stored about it. Add new user tables here. */
export async function deleteUser(db: Db, userId: string) {
  await db.batch([
    db.prepare('DELETE FROM sessions WHERE user_id = ?').bind(userId),
    db.prepare('DELETE FROM login_codes WHERE user_id = ?').bind(userId),
    db.prepare('DELETE FROM oauth_states WHERE link_user_id = ?').bind(userId),
    db.prepare('DELETE FROM identities WHERE user_id = ?').bind(userId),
    db.prepare('DELETE FROM sync_docs WHERE user_id = ?').bind(userId),
    ...deleteFriendsStatements(db, userId),
    db.prepare('DELETE FROM users WHERE id = ?').bind(userId),
  ]);
}

/** Everything stored about a user (GDPR data export). Add new user tables here. */
export async function exportUser(db: Db, userId: string, now: number) {
  const user = await getUser(db, userId);
  if (!user) throw new AccountError('not_found', 404);
  const identities = await listIdentities(db, userId);
  const sessions = (await db.prepare('SELECT platform, created_at, expires_at FROM sessions WHERE user_id = ? ORDER BY created_at').bind(userId).all<SessionRow>()).results;
  const iso = (ms: number) => new Date(ms).toISOString();
  return {
    exportedAt: iso(now),
    account: { id: user.id, displayName: user.display_name, email: user.email, createdAt: iso(user.created_at) },
    signInMethods: identities.map((i) => ({
      provider: i.provider, providerUserId: i.provider_user_id, email: i.email, emailVerified: !!i.email_verified, linkedAt: iso(i.created_at),
    })),
    sessions: sessions.map((s) => ({ platform: s.platform, createdAt: iso(s.created_at), expiresAt: iso(s.expires_at) })),
    syncedData: await exportDocs(db, userId),
    friends: await exportFriends(db, userId),
  };
}

// ---- Sessions ------------------------------------------------------------------------------

export async function createSession(db: Db, userId: string, platform: Platform, now: number) {
  const token = randomToken(32);
  const expiresAt = now + SESSION_TTL;
  await db.prepare('INSERT INTO sessions (user_id, token_hash, platform, created_at, expires_at) VALUES (?, ?, ?, ?, ?)')
    .bind(userId, await sha256Hex(token), platform, now, expiresAt).run();
  return { token, expiresAt };
}

/** The live session for a token, extended when it is in its last 15 days (`refreshed`). */
export async function findSession(db: Db, token: string, now: number): Promise<(SessionRow & { refreshed: boolean }) | null> {
  const hash = await sha256Hex(token);
  const row = await db.prepare('SELECT * FROM sessions WHERE token_hash = ?').bind(hash).first<SessionRow>();
  if (!row) return null;
  if (row.expires_at <= now) {
    await db.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(hash).run();
    return null;
  }
  if (row.expires_at - now < SESSION_TTL - SESSION_REFRESH_AFTER) {
    row.expires_at = now + SESSION_TTL;
    await db.prepare('UPDATE sessions SET expires_at = ? WHERE token_hash = ?').bind(row.expires_at, hash).run();
    return { ...row, refreshed: true };
  }
  return { ...row, refreshed: false };
}

export async function deleteSession(db: Db, tokenHash: string) {
  await db.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(tokenHash).run();
}

export async function deleteAllSessions(db: Db, userId: string) {
  await db.prepare('DELETE FROM sessions WHERE user_id = ?').bind(userId).run();
}

// ---- OAuth states, one-time codes and link tickets ---------------------------------------------

export async function saveState(db: Db, s: OAuthState) {
  await db.prepare('INSERT INTO oauth_states (state, provider, binder_hash, code_verifier, nonce, platform, challenge, link_user_id, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)')
    .bind(s.state, s.provider, s.binder_hash, s.code_verifier, s.nonce, s.platform, s.challenge, s.link_user_id, s.expires_at).run();
}

/** Reads and deletes a state: each can be used once. */
export async function takeState(db: Db, state: string) {
  const row = await db.prepare('SELECT * FROM oauth_states WHERE state = ?').bind(state).first<OAuthState>();
  if (row) await db.prepare('DELETE FROM oauth_states WHERE state = ?').bind(state).run();
  return row;
}

export async function createCode(db: Db, userId: string, kind: 'login' | 'link', challenge: string | null, ttl: number, now: number) {
  const code = randomToken(32);
  await db.prepare('INSERT INTO login_codes (user_id, code_hash, kind, challenge, expires_at) VALUES (?, ?, ?, ?, ?)')
    .bind(userId, await sha256Hex(code), kind, challenge, now + ttl).run();
  return code;
}

/** Reads and deletes a one-time code or link ticket; null when unknown, expired or of another kind. */
export async function takeCode(db: Db, code: string, kind: 'login' | 'link', now: number) {
  const hash = await sha256Hex(code);
  const row = await db.prepare('SELECT user_id, kind, challenge, expires_at FROM login_codes WHERE code_hash = ?').bind(hash)
    .first<{ user_id: string; kind: string; challenge: string | null; expires_at: number }>();
  if (!row) return null;
  await db.prepare('DELETE FROM login_codes WHERE code_hash = ?').bind(hash).run();
  return row.kind === kind && row.expires_at > now ? row : null;
}

/** Drops expired states, codes, sessions and rate-limit windows. Cheap; run on sign-in starts. */
export async function cleanup(db: Db, now: number) {
  await db.batch([
    db.prepare('DELETE FROM oauth_states WHERE expires_at < ?').bind(now),
    db.prepare('DELETE FROM login_codes WHERE expires_at < ?').bind(now),
    db.prepare('DELETE FROM sessions WHERE expires_at < ?').bind(now),
    db.prepare('DELETE FROM rate_limits WHERE expires_at < ?').bind(now),
  ]);
}

// ---- Rate limiting -------------------------------------------------------------------------

/** Fixed-window counter per key. True while `key` has made at most `limit` requests this window. */
export async function rateLimit(db: Db, key: string, limit: number, windowMs: number, now: number): Promise<boolean> {
  const window = Math.floor(now / windowMs);
  const row = await db.prepare('INSERT INTO rate_limits (key, count, expires_at) VALUES (?, 1, ?) ON CONFLICT(key) DO UPDATE SET count = count + 1 RETURNING count')
    .bind(`${key}:${window}`, (window + 1) * windowMs).first<{ count: number }>();
  return (row?.count ?? 1) <= limit;
}
