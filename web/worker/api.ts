// The accounts API: /api/auth/* (sign-in, sessions), /api/account (profile, linked sign-in
// methods, export, deletion), /api/sync/* (collection, decks and settings across devices, sync.ts)
// and /api/friends/* (friends and head-to-head scores, friends.ts). Routes and flows are described in web/README.md → Accounts.
// Client ports: web/src/lib/account.ts ↔ OnePieceTCG/OnePieceTCG/Account/Account.swift
// (error codes, callback URLs, which sign-in methods can be removed).

import {
  AccountError, LINK_TICKET_TTL, LOGIN_CODE_TTL, SESSION_TTL, STATE_TTL,
  cleanup, createCode, createSession, deleteAllSessions, deleteSession, deleteUser, exportUser, findSession,
  getUser, listIdentities, rateLimit, resolveUser, saveState, takeCode, takeState, unlinkIdentity,
  type Db, type Platform, type Provider, type ProviderIdentity, type SessionRow,
} from './db';
import { randomToken, s256, safeEqual, sha256Hex } from './crypto';
import { SyncError, parseChanges, pullDocs, pushDocs } from './sync';
import { FriendsError, addFriend, friendGames, newFriendCode, overview, removeFriend, setName } from './friends';
import type { AuthProvider, NativeAppleVerifier } from './providers';

export const PROVIDERS: Provider[] = ['apple', 'google', 'discord'];
/** The iOS app's callback (ASWebAuthenticationSession's callbackURLScheme). */
export const IOS_CALLBACK = 'logposedeck://auth';
/** Where the website lands after signing in (its hash router's Settings page). */
export const WEB_RETURN = '/#/settings';
export const SESSION_COOKIE = '__Host-lpd_session';
export const BINDER_COOKIE = '__Host-lpd_oauth';

/** Requests per IP per 10 minutes on /api/auth/* (sign-in starts, callbacks, token swaps). */
export const AUTH_RATE_LIMIT = 30;
/** Requests per IP per 10 minutes on the rest of the API. */
export const API_RATE_LIMIT = 300;
const RATE_WINDOW = 10 * 60 * 1000;

export interface ApiDeps {
  db: Db;
  /** Configured providers only. */
  providers: Partial<Record<Provider, AuthProvider>>;
  nativeApple: NativeAppleVerifier | null;
  /** Public origin, e.g. https://logposedeck.com. */
  origin: string;
  now: () => number;
}

type Session = SessionRow & { refreshed: boolean; token: string; viaCookie: boolean };

const noStore = { 'Cache-Control': 'no-store' };

function json(data: unknown, status = 200, headers: HeadersInit = {}) {
  const h = new Headers(headers);
  h.set('Content-Type', 'application/json; charset=utf-8');
  for (const [k, v] of Object.entries(noStore)) h.set(k, v);
  return new Response(JSON.stringify(data), { status, headers: h });
}

const error = (code: string, status: number, headers?: HeadersInit) => json({ error: code }, status, headers);

function redirect(location: string, status = 302, cookies: string[] = []) {
  const h = new Headers({ Location: location, ...noStore });
  for (const c of cookies) h.append('Set-Cookie', c);
  return new Response(null, { status, headers: h });
}

export function getCookie(request: Request, name: string): string | null {
  for (const part of (request.headers.get('Cookie') ?? '').split(';')) {
    const [k, ...v] = part.trim().split('=');
    if (k === name) return v.join('=');
  }
  return null;
}

const sessionCookie = (token: string, maxAgeSec: number) =>
  `${SESSION_COOKIE}=${token}; Path=/; Max-Age=${maxAgeSec}; HttpOnly; Secure; SameSite=Lax`;
const clearSessionCookie = () => sessionCookie('', 0);
// SameSite=None: Apple returns with a cross-site POST, which would drop a Lax cookie.
const binderCookie = (value: string, maxAgeSec: number) =>
  `${BINDER_COOKIE}=${value}; Path=/; Max-Age=${maxAgeSec}; HttpOnly; Secure; SameSite=None`;

const isProvider = (p: string): p is Provider => (PROVIDERS as string[]).includes(p);
/** An S256 challenge: base64url of 32 bytes. */
const isChallenge = (c: string | null): c is string => !!c && /^[A-Za-z0-9_-]{43}$/.test(c);

async function readJson<T>(request: Request): Promise<Partial<T>> {
  try {
    const body = await request.json();
    return body && typeof body === 'object' ? body as Partial<T> : {};
  } catch {
    return {};
  }
}

export async function handleApi(request: Request, deps: ApiDeps): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, '');
  const method = request.method.toUpperCase();
  const { db } = deps;
  const now = deps.now();
  const ip = request.headers.get('CF-Connecting-IP') ?? 'unknown';

  const isAuth = path.startsWith('/api/auth/');
  if (!(await rateLimit(db, `${isAuth ? 'auth' : 'api'}:${ip}`, isAuth ? AUTH_RATE_LIMIT : API_RATE_LIMIT, RATE_WINDOW, now))) {
    const retry = { 'Retry-After': String(Math.ceil((RATE_WINDOW - (now % RATE_WINDOW)) / 1000)) };
    if (method === 'GET' && /\/(start|callback)$/.test(path)) return finishError('rate_limited', guessPlatform(url));
    return error('rate_limited', 429, retry);
  }

  // ---- session helpers ----
  const readSession = async (): Promise<Session | null> => {
    const auth = request.headers.get('Authorization');
    const bearer = auth?.startsWith('Bearer ') ? auth.slice(7).trim() : null;
    const token = bearer || getCookie(request, SESSION_COOKIE);
    if (!token) return null;
    const s = await findSession(db, token, now);
    return s ? { ...s, token, viaCookie: !bearer } : null;
  };
  /** Cookie-authenticated writes must come from our own pages (CSRF). Bearer tokens can't be forged cross-site. */
  const sameOrigin = (s: Session) => !s.viaCookie || request.headers.get('Origin') === deps.origin || request.headers.get('Origin') === url.origin;
  const withRefresh = (s: Session, res: Response) => {
    if (s.refreshed && s.viaCookie) res.headers.append('Set-Cookie', sessionCookie(s.token, SESSION_TTL / 1000));
    return res;
  };
  const requireSession = async (): Promise<Session | Response> => {
    const s = await readSession();
    if (!s) return error('unauthorized', 401);
    if (method !== 'GET' && !sameOrigin(s)) return error('forbidden', 403);
    return s;
  };

  // ---- routes ----
  if (path === '/api/auth/config' && method === 'GET') {
    return json({
      accounts: true,
      providers: PROVIDERS.filter((p) => deps.providers[p]),
      nativeApple: !!deps.nativeApple,
    });
  }

  let m = path.match(/^\/api\/auth\/([a-z]+)\/start$/);
  if (m && method === 'GET') return start(m[1]);

  m = path.match(/^\/api\/auth\/([a-z]+)\/callback$/);
  if (m && (method === 'GET' || method === 'POST')) return callback(m[1]);

  if (path === '/api/auth/token' && method === 'POST') {
    const body = await readJson<{ code: string; verifier: string }>(request);
    if (typeof body.code !== 'string' || typeof body.verifier !== 'string') return error('bad_request', 400);
    const row = await takeCode(db, body.code, 'login', now);
    if (!row || !row.challenge || !safeEqual(await s256(body.verifier), row.challenge)) return error('expired', 400);
    const session = await createSession(db, row.user_id, 'ios', now);
    return json(session);
  }

  if (path === '/api/auth/apple/native' && method === 'POST') {
    if (!deps.nativeApple) return error('unavailable', 503);
    const body = await readJson<{ identityToken: string; nonce: string; name: string }>(request);
    if (typeof body.identityToken !== 'string' || typeof body.nonce !== 'string') return error('bad_request', 400);
    let identity: ProviderIdentity;
    try {
      identity = await deps.nativeApple.verify(body.identityToken, body.nonce, typeof body.name === 'string' ? body.name : null);
    } catch {
      return error('failed', 401);
    }
    const current = request.headers.has('Authorization') ? await readSession() : null;
    if (request.headers.has('Authorization') && !current) return error('unauthorized', 401);
    try {
      const { userId } = await resolveUser(db, identity, now, current?.user_id);
      if (current) return json({ linked: 'apple' });
      return json(await createSession(db, userId, 'ios', now));
    } catch (e) {
      if (e instanceof AccountError) return error(e.code, e.status);
      throw e;
    }
  }

  if (path === '/api/auth/link-ticket' && method === 'POST') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    return withRefresh(s, json({ ticket: await createCode(db, s.user_id, 'link', null, LINK_TICKET_TTL, now) }));
  }

  if (path === '/api/auth/refresh' && method === 'POST') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    await deleteSession(db, s.token_hash);
    const next = await createSession(db, s.user_id, s.platform, now);
    if (s.viaCookie) return json({ expiresAt: next.expiresAt }, 200, { 'Set-Cookie': sessionCookie(next.token, SESSION_TTL / 1000) });
    return json(next);
  }

  if (path === '/api/auth/signout' && method === 'POST') {
    const s = await readSession();
    if (s) {
      if (!sameOrigin(s)) return error('forbidden', 403);
      if (url.searchParams.get('all') === '1') await deleteAllSessions(db, s.user_id);
      else await deleteSession(db, s.token_hash);
    }
    return json({ ok: true }, 200, { 'Set-Cookie': clearSessionCookie() });
  }

  if (path === '/api/account' && method === 'GET') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    const user = await getUser(db, s.user_id);
    if (!user) return error('unauthorized', 401);
    const identities = await listIdentities(db, s.user_id);
    return withRefresh(s, json({
      user: { id: user.id, displayName: user.display_name, email: user.email, createdAt: new Date(user.created_at).toISOString() },
      identities: identities.map((i) => ({ provider: i.provider, email: i.email, createdAt: new Date(i.created_at).toISOString() })),
      session: { platform: s.platform, expiresAt: s.expires_at },
    }));
  }

  if (path === '/api/account/export' && method === 'GET') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    const data = await exportUser(db, s.user_id, now);
    return withRefresh(s, json(data, 200, { 'Content-Disposition': `attachment; filename="logposedeck-account-${data.exportedAt.slice(0, 10)}.json"` }));
  }

  m = path.match(/^\/api\/account\/identities\/([a-z]+)$/);
  if (m && method === 'DELETE') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    if (!isProvider(m[1])) return error('not_found', 404);
    try {
      await unlinkIdentity(db, s.user_id, m[1]);
    } catch (e) {
      if (e instanceof AccountError) return error(e.code, e.status);
      throw e;
    }
    return withRefresh(s, json({ ok: true }));
  }

  if ((path === '/api/sync/pull' || path === '/api/sync/push') && method === 'POST') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    const body = await readJson<{ known: unknown; changes: unknown }>(request);
    try {
      if (path === '/api/sync/pull') return withRefresh(s, json(await pullDocs(db, s.user_id, body.known)));
      return withRefresh(s, json(await pushDocs(db, s.user_id, parseChanges(body), now)));
    } catch (e) {
      if (e instanceof SyncError) return error(e.code, e.status);
      throw e;
    }
  }

  if (path === '/api/friends' || path.startsWith('/api/friends/')) {
    const s = await requireSession();
    if (s instanceof Response) return s;
    try {
      const out = await friends(s.user_id);
      return out ? withRefresh(s, json(out)) : error('not_found', 404);
    } catch (e) {
      if (e instanceof FriendsError) return error(e.code, e.status);
      throw e;
    }
  }

  if (path === '/api/account' && method === 'DELETE') {
    const s = await requireSession();
    if (s instanceof Response) return s;
    await deleteUser(db, s.user_id);
    return json({ ok: true }, 200, s.viaCookie ? { 'Set-Cookie': clearSessionCookie() } : {});
  }

  return error('not_found', 404);

  // ---- friends (friends.ts) ----

  async function friends(userId: string): Promise<unknown> {
    if (path === '/api/friends' && method === 'GET') return overview(db, userId, now);
    if (path === '/api/friends' && method === 'POST') {
      const body = await readJson<{ code: string }>(request);
      return { friend: await addFriend(db, userId, body.code, now) };
    }
    if (path === '/api/friends/name' && method === 'PUT') {
      const body = await readJson<{ name: string | null }>(request);
      return setName(db, userId, body.name ?? null, now);
    }
    if (path === '/api/friends/code' && method === 'POST') return newFriendCode(db, userId, now);
    const f = path.match(/^\/api\/friends\/([A-Za-z0-9_-]{1,64})(\/games)?$/);
    if (f && f[2] && method === 'GET') return friendGames(db, userId, f[1]);
    if (f && !f[2] && method === 'DELETE') {
      await removeFriend(db, userId, f[1]);
      return { ok: true };
    }
    return null;
  }

  // ---- sign-in flow ----

  async function start(name: string): Promise<Response> {
    const platform: Platform = url.searchParams.get('platform') === 'ios' ? 'ios' : 'web';
    const provider = isProvider(name) ? deps.providers[name] : undefined;
    if (!isProvider(name) || !provider) return finishError('unavailable', platform);
    const challenge = url.searchParams.get('challenge');
    if (platform === 'ios' && !isChallenge(challenge)) return finishError('failed', platform);

    let linkUserId: string | null = null;
    const ticket = url.searchParams.get('ticket');
    if (ticket) {
      const row = await takeCode(db, ticket, 'link', now);
      if (!row) return finishError('expired', platform);
      linkUserId = row.user_id;
    }

    await cleanup(db, now);
    const state = randomToken(32);
    const binder = randomToken(32);
    const codeVerifier = randomToken(32);
    const nonce = randomToken(16);
    await saveState(db, {
      state, provider: name, binder_hash: await sha256Hex(binder), code_verifier: codeVerifier, nonce,
      platform, challenge: platform === 'ios' ? challenge : null, link_user_id: linkUserId, expires_at: now + STATE_TTL,
    });
    return redirect(provider.authorizationURL(state, codeVerifier, nonce).toString(), 302, [binderCookie(binder, STATE_TTL / 1000)]);
  }

  async function callback(name: string): Promise<Response> {
    const params = method === 'POST'
      ? new URLSearchParams(await request.text())
      : url.searchParams;
    const stateParam = params.get('state');
    const saved = stateParam ? await takeState(db, stateParam) : null;
    const platform = saved?.platform ?? 'web';
    const binder = getCookie(request, BINDER_COOKIE);
    const clear = [binderCookie('', 0)];
    if (!saved || saved.provider !== name || saved.expires_at <= now || !binder || !safeEqual(await sha256Hex(binder), saved.binder_hash)) {
      return finishError('expired', platform, clear);
    }
    if (params.get('error')) {
      const e = params.get('error');
      return finishError(e === 'access_denied' || e === 'user_cancelled_authorize' ? 'cancelled' : 'failed', platform, clear);
    }
    const provider = deps.providers[saved.provider];
    const code = params.get('code');
    if (!provider || !code) return finishError('failed', platform, clear);

    let identity: ProviderIdentity;
    try {
      identity = await provider.exchange(code, saved.code_verifier ?? '', saved.nonce ?? '', method === 'POST' ? params : undefined);
    } catch {
      return finishError('failed', platform, clear);
    }

    let userId: string;
    try {
      ({ userId } = await resolveUser(db, identity, now, saved.link_user_id));
    } catch (e) {
      if (e instanceof AccountError) return finishError(e.code, platform, clear);
      throw e;
    }

    const linking = !!saved.link_user_id;
    if (platform === 'ios') {
      if (linking) return redirect(`${IOS_CALLBACK}?linked=${saved.provider}`, 302, clear);
      const oneTime = await createCode(db, userId, 'login', saved.challenge, LOGIN_CODE_TTL, now);
      return redirect(`${IOS_CALLBACK}?code=${encodeURIComponent(oneTime)}`, 302, clear);
    }
    if (linking) return redirect(`${deps.origin}${WEB_RETURN}?linked=${saved.provider}`, 303, clear);
    const session = await createSession(db, userId, 'web', now);
    return redirect(`${deps.origin}${WEB_RETURN}?signed_in=${saved.provider}`, 303, [...clear, sessionCookie(session.token, SESSION_TTL / 1000)]);
  }

  function finishError(code: string, platform: Platform, cookies: string[] = []): Response {
    if (platform === 'ios') return redirect(`${IOS_CALLBACK}?error=${code}`, 302, cookies);
    return redirect(`${deps.origin}${WEB_RETURN}?auth_error=${code}`, 303, cookies);
  }
}

function guessPlatform(url: URL): Platform {
  return url.searchParams.get('platform') === 'ios' ? 'ios' : 'web';
}

/** Response for every /api route while the stage has no D1 database or no provider set up. */
export function accountsUnavailable(request: Request): Response {
  const path = new URL(request.url).pathname;
  if (path === '/api/auth/config') return json({ accounts: false, providers: [], nativeApple: false });
  return error('unavailable', 503);
}
