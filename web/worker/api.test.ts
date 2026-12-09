import { beforeEach, describe, expect, it } from 'vitest';
import { AUTH_RATE_LIMIT, BINDER_COOKIE, SESSION_COOKIE, handleApi, accountsUnavailable, type ApiDeps } from './api';
import { s256, sha256Hex } from './crypto';
import { SESSION_TTL } from './db';
import { appleName } from './providers';
import { fakeProvider, testDb } from './testing';

const ORIGIN = 'https://logposedeck.com';
let db: ReturnType<typeof testDb>;
let google: ReturnType<typeof fakeProvider>;
let discord: ReturnType<typeof fakeProvider>;
let apple: ReturnType<typeof fakeProvider>;
let now: number;
let nativeSubject: { subject: string; email: string | null } | null;
let deps: ApiDeps;
let ipCounter = 0;

beforeEach(() => {
  db = testDb();
  google = fakeProvider('google');
  discord = fakeProvider('discord');
  apple = fakeProvider('apple');
  now = Date.UTC(2026, 11, 8);
  nativeSubject = { subject: 'apple-native', email: 'native@privaterelay.appleid.com' };
  deps = {
    db, providers: { google, discord, apple }, origin: ORIGIN, now: () => now,
    nativeApple: {
      async verify(token, nonce, name) {
        if (token !== 'good-token' || nonce !== 'raw-nonce' || !nativeSubject) throw new Error('bad token');
        return { provider: 'apple', subject: nativeSubject.subject, email: nativeSubject.email, emailVerified: true, name: name ?? null };
      },
    },
  };
  ipCounter++;
});

interface Req { method?: string; body?: unknown; form?: Record<string, string>; cookies?: Record<string, string>; bearer?: string; origin?: string | null; ip?: string }
function call(path: string, r: Req = {}) {
  const headers = new Headers({ 'CF-Connecting-IP': r.ip ?? `10.0.0.${ipCounter}` });
  if (r.cookies) headers.set('Cookie', Object.entries(r.cookies).map(([k, v]) => `${k}=${v}`).join('; '));
  if (r.bearer) headers.set('Authorization', `Bearer ${r.bearer}`);
  if (r.origin !== null) headers.set('Origin', r.origin ?? ORIGIN);
  let body: BodyInit | undefined;
  if (r.form) { body = new URLSearchParams(r.form).toString(); headers.set('Content-Type', 'application/x-www-form-urlencoded'); }
  if (r.body !== undefined) { body = JSON.stringify(r.body); headers.set('Content-Type', 'application/json'); }
  return handleApi(new Request(ORIGIN + path, { method: r.method ?? 'GET', headers, body }), deps);
}

function cookiesOf(res: Response): Record<string, string> {
  const out: Record<string, string> = {};
  for (const c of res.headers.getSetCookie()) {
    const [kv] = c.split(';');
    const [k, ...v] = kv.split('=');
    out[k] = v.join('=');
  }
  return out;
}

/** Runs a whole web sign-in: start → provider → callback. Returns the callback response. */
async function webSignIn(provider: 'google' | 'discord' | 'apple' = 'google', query = '', extraCookies: Record<string, string> = {}) {
  const start = await call(`/api/auth/${provider}/start${query}`, { cookies: extraCookies });
  expect(start.status).toBe(302);
  const to = new URL(start.headers.get('Location')!);
  const binder = cookiesOf(start)[BINDER_COOKIE];
  const state = to.searchParams.get('state')!;
  if (provider === 'apple') {
    return call(`/api/auth/apple/callback`, { method: 'POST', form: { state, code: 'c', user: '{"name":{"firstName":"Nami","lastName":"N"}}' }, cookies: { [BINDER_COOKIE]: binder }, origin: 'https://appleid.apple.com' });
  }
  return call(`/api/auth/${provider}/callback?state=${state}&code=the-code`, { cookies: { [BINDER_COOKIE]: binder } });
}

async function webSession(provider: 'google' | 'discord' | 'apple' = 'google') {
  const res = await webSignIn(provider);
  const token = cookiesOf(res)[SESSION_COOKIE];
  expect(token).toBeTruthy();
  return token;
}

async function account(cookie: string) {
  return (await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } })).json() as Promise<{
    user: { id: string; displayName: string | null; email: string | null }; identities: { provider: string; email: string | null }[];
  }>;
}

describe('config', () => {
  it('lists the configured providers', async () => {
    deps.providers = { google, discord };
    expect(await (await call('/api/auth/config')).json()).toEqual({ accounts: true, providers: ['google', 'discord'], nativeApple: true });
  });

  it('says accounts are off when the stage has no database', async () => {
    expect(await accountsUnavailable(new Request(`${ORIGIN}/api/auth/config`)).json()).toEqual({ accounts: false, providers: [], nativeApple: false });
    expect(accountsUnavailable(new Request(`${ORIGIN}/api/account`)).status).toBe(503);
  });
});

describe('web sign-in', () => {
  it('signs in with a session cookie that is stored hashed', async () => {
    google.as({ subject: 'g-1', email: 'Luffy@Example.com', emailVerified: true, name: 'Luffy' });
    const res = await webSignIn('google');
    expect(res.status).toBe(303);
    expect(res.headers.get('Location')).toBe(`${ORIGIN}/#/settings?signed_in=google`);
    const setCookies = res.headers.getSetCookie().join('\n');
    expect(setCookies).toMatch(/__Host-lpd_session=[^;]+; Path=\/; Max-Age=2592000; HttpOnly; Secure; SameSite=Lax/);
    const token = cookiesOf(res)[SESSION_COOKIE];
    expect(token.length).toBeGreaterThanOrEqual(43);
    const rows = db.raw.prepare('SELECT token_hash FROM sessions').all() as { token_hash: string }[];
    expect(rows).toEqual([{ token_hash: await sha256Hex(token) }]);
    expect(JSON.stringify(db.raw.prepare('SELECT * FROM sessions').all())).not.toContain(token);
    const a = await account(token);
    expect(a.user.displayName).toBe('Luffy');
    expect(a.user.email).toBe('luffy@example.com');
    expect(a.identities).toEqual([{ provider: 'google', email: 'luffy@example.com', createdAt: new Date(now).toISOString() }]);
  });

  it('passes the PKCE verifier and nonce from the start to the code exchange', async () => {
    const start = await call('/api/auth/google/start');
    const to = new URL(start.headers.get('Location')!);
    await call(`/api/auth/google/callback?state=${to.searchParams.get('state')}&code=abc`, { cookies: { [BINDER_COOKIE]: cookiesOf(start)[BINDER_COOKIE] } });
    expect(google.calls).toEqual([{ code: 'abc', verifier: to.searchParams.get('verifier'), nonce: to.searchParams.get('nonce') }]);
  });

  it('takes Apple’s form_post callback and its one-time name', async () => {
    apple.as({ subject: 'a-1', email: 'x@privaterelay.appleid.com', emailVerified: true });
    const res = await webSignIn('apple');
    expect(res.headers.get('Location')).toBe(`${ORIGIN}/#/settings?signed_in=apple`);
    expect(appleName(new URLSearchParams({ user: '{"name":{"firstName":"Nami","lastName":"N"}}' }))).toBe('Nami N');
    expect(appleName(new URLSearchParams({ user: 'not json' }))).toBeNull();
  });

  it('rejects a callback without the browser that started it, or with a reused or expired state', async () => {
    const start = await call('/api/auth/google/start');
    const state = new URL(start.headers.get('Location')!).searchParams.get('state');
    const binder = cookiesOf(start)[BINDER_COOKIE];
    const noCookie = await call(`/api/auth/google/callback?state=${state}&code=x`);
    expect(noCookie.headers.get('Location')).toBe(`${ORIGIN}/#/settings?auth_error=expired`);
    // The failed attempt used the state up.
    const reused = await call(`/api/auth/google/callback?state=${state}&code=x`, { cookies: { [BINDER_COOKIE]: binder } });
    expect(reused.headers.get('Location')).toContain('auth_error=expired');

    const start2 = await call('/api/auth/google/start');
    now += 11 * 60 * 1000;
    const late = await call(`/api/auth/google/callback?state=${new URL(start2.headers.get('Location')!).searchParams.get('state')}&code=x`, { cookies: { [BINDER_COOKIE]: cookiesOf(start2)[BINDER_COOKIE] } });
    expect(late.headers.get('Location')).toContain('auth_error=expired');
    expect(google.calls).toEqual([]);
  });

  it('rejects a state used on another provider’s callback', async () => {
    const start = await call('/api/auth/google/start');
    const state = new URL(start.headers.get('Location')!).searchParams.get('state');
    const res = await call(`/api/auth/discord/callback?state=${state}&code=x`, { cookies: { [BINDER_COOKIE]: cookiesOf(start)[BINDER_COOKIE] } });
    expect(res.headers.get('Location')).toContain('auth_error=expired');
  });

  it('reports a cancelled or failed sign-in', async () => {
    const start = await call('/api/auth/discord/start');
    const state = new URL(start.headers.get('Location')!).searchParams.get('state');
    const res = await call(`/api/auth/discord/callback?state=${state}&error=access_denied`, { cookies: { [BINDER_COOKIE]: cookiesOf(start)[BINDER_COOKIE] } });
    expect(res.headers.get('Location')).toBe(`${ORIGIN}/#/settings?auth_error=cancelled`);
    discord.fail = true;
    expect((await webSignIn('discord')).headers.get('Location')).toContain('auth_error=failed');
  });

  it('refuses a provider that is not set up', async () => {
    deps.providers = { google };
    expect((await call('/api/auth/discord/start')).headers.get('Location')).toContain('auth_error=unavailable');
    expect((await call('/api/auth/github/start')).headers.get('Location')).toContain('auth_error=unavailable');
  });

  it('signs the same person in again as the same user', async () => {
    google.as({ subject: 'g-1', name: 'Zoro' });
    const first = await account(await webSession());
    const second = await account(await webSession());
    expect(second.user.id).toBe(first.user.id);
    expect(db.raw.prepare('SELECT COUNT(*) AS n FROM users').get()).toEqual({ n: 1 });
  });
});

describe('account linking', () => {
  it('links providers that vouch for the same verified email', async () => {
    google.as({ subject: 'g-1', email: 'sanji@example.com', emailVerified: true });
    discord.as({ subject: 'd-1', email: 'SANJI@example.com', emailVerified: true });
    const g = await account(await webSession('google'));
    const d = await account(await webSession('discord'));
    expect(d.user.id).toBe(g.user.id);
    expect(d.identities.map((i) => i.provider)).toEqual(['google', 'discord']);
  });

  it('keeps accounts apart when the email is not verified', async () => {
    google.as({ subject: 'g-1', email: 'usopp@example.com', emailVerified: true });
    discord.as({ subject: 'd-1', email: 'usopp@example.com', emailVerified: false });
    const g = await account(await webSession('google'));
    const d = await account(await webSession('discord'));
    expect(d.user.id).not.toBe(g.user.id);
  });

  it('links another provider to the signed-in account with a ticket', async () => {
    google.as({ subject: 'g-1', email: 'robin@example.com', emailVerified: true });
    discord.as({ subject: 'd-9', email: 'other@example.com', emailVerified: true });
    const cookie = await webSession('google');
    const t = await call('/api/auth/link-ticket', { method: 'POST', cookies: { [SESSION_COOKIE]: cookie } });
    const { ticket } = await t.json() as { ticket: string };
    const res = await webSignIn('discord', `?ticket=${ticket}`);
    expect(res.headers.get('Location')).toBe(`${ORIGIN}/#/settings?linked=discord`);
    expect(cookiesOf(res)[SESSION_COOKIE]).toBeUndefined();
    expect((await account(cookie)).identities.map((i) => i.provider)).toEqual(['google', 'discord']);
    // A ticket works once.
    expect((await call(`/api/auth/discord/start?ticket=${ticket}`)).headers.get('Location')).toContain('auth_error=expired');
  });

  it('refuses to link a sign-in that belongs to another account', async () => {
    discord.as({ subject: 'd-1' });
    await webSession('discord');
    google.as({ subject: 'g-1' });
    const cookie = await webSession('google');
    const { ticket } = await (await call('/api/auth/link-ticket', { method: 'POST', cookies: { [SESSION_COOKIE]: cookie } })).json() as { ticket: string };
    expect((await webSignIn('discord', `?ticket=${ticket}`)).headers.get('Location')).toContain('auth_error=identity_in_use');
  });

  it('removes a sign-in method but never the last one', async () => {
    google.as({ subject: 'g-1', email: 'franky@example.com', emailVerified: true });
    discord.as({ subject: 'd-1', email: 'franky@example.com', emailVerified: true });
    const cookie = await webSession('google');
    await webSession('discord');
    const del = (p: string) => call(`/api/account/identities/${p}`, { method: 'DELETE', cookies: { [SESSION_COOKIE]: cookie } });
    expect((await del('google')).status).toBe(200);
    expect((await account(cookie)).identities.map((i) => i.provider)).toEqual(['discord']);
    const last = await del('discord');
    expect(last.status).toBe(409);
    expect(await last.json()).toEqual({ error: 'last_identity' });
    expect((await del('apple')).status).toBe(404);
  });
});

describe('iOS sign-in', () => {
  it('returns a one-time code to the app, swapped for a token with the app’s verifier', async () => {
    const verifier = 'v'.repeat(43);
    const challenge = await s256(verifier);
    const start = await call(`/api/auth/google/start?platform=ios&challenge=${challenge}`);
    const state = new URL(start.headers.get('Location')!).searchParams.get('state');
    const cb = await call(`/api/auth/google/callback?state=${state}&code=x`, { cookies: { [BINDER_COOKIE]: cookiesOf(start)[BINDER_COOKIE] } });
    const back = new URL(cb.headers.get('Location')!);
    expect(back.protocol).toBe('logposedeck:');
    expect(cookiesOf(cb)[SESSION_COOKIE]).toBeUndefined();
    const code = back.searchParams.get('code')!;

    expect((await call('/api/auth/token', { method: 'POST', body: { code, verifier: 'w'.repeat(43) } })).status).toBe(400);
    // The wrong verifier burned the code (an interceptor gets one try).
    expect((await call('/api/auth/token', { method: 'POST', body: { code, verifier } })).status).toBe(400);
  });

  it('gives a bearer token for the right verifier, usable once per code', async () => {
    const verifier = 'abc'.repeat(15);
    const start = await call(`/api/auth/discord/start?platform=ios&challenge=${await s256(verifier)}`);
    const state = new URL(start.headers.get('Location')!).searchParams.get('state');
    const cb = await call(`/api/auth/discord/callback?state=${state}&code=x`, { cookies: { [BINDER_COOKIE]: cookiesOf(start)[BINDER_COOKIE] } });
    const code = new URL(cb.headers.get('Location')!).searchParams.get('code')!;
    const res = await call('/api/auth/token', { method: 'POST', body: { code, verifier }, origin: null });
    expect(res.status).toBe(200);
    const { token, expiresAt } = await res.json() as { token: string; expiresAt: number };
    expect(expiresAt).toBe(now + SESSION_TTL);
    expect((await call('/api/account', { bearer: token, origin: null })).status).toBe(200);
    expect((await call('/api/auth/token', { method: 'POST', body: { code, verifier } })).status).toBe(400);
  });

  it('needs a challenge to start', async () => {
    expect((await call('/api/auth/google/start?platform=ios')).headers.get('Location')).toBe('logposedeck://auth?error=failed');
  });

  it('signs in natively with Apple, and links Apple to a signed-in account', async () => {
    const res = await call('/api/auth/apple/native', { method: 'POST', body: { identityToken: 'good-token', nonce: 'raw-nonce', name: 'Brook' }, origin: null });
    const { token } = await res.json() as { token: string };
    const me = await (await call('/api/account', { bearer: token, origin: null })).json() as { user: { displayName: string } };
    expect(me.user.displayName).toBe('Brook');
    expect((await call('/api/auth/apple/native', { method: 'POST', body: { identityToken: 'forged', nonce: 'raw-nonce' } })).status).toBe(401);

    google.as({ subject: 'g-7' });
    const other = await webSession('google');
    const { ticket } = await (await call('/api/auth/link-ticket', { method: 'POST', cookies: { [SESSION_COOKIE]: other } })).json() as { ticket: string };
    expect(ticket).toBeTruthy();
    nativeSubject = { subject: 'apple-2', email: null };
    const bearerLogin = await call('/api/auth/apple/native', { method: 'POST', body: { identityToken: 'good-token', nonce: 'raw-nonce' }, origin: null });
    const t2 = (await bearerLogin.json() as { token: string }).token;
    google.as({ subject: 'g-8' });
    const linkRes = await call('/api/auth/apple/native', { method: 'POST', bearer: t2, body: { identityToken: 'good-token', nonce: 'raw-nonce' }, origin: null });
    expect(await linkRes.json()).toEqual({ linked: 'apple' });
  });
});

describe('sessions', () => {
  it('slides the expiry forward when used in its last 15 days, and expires after 30 idle days', async () => {
    const cookie = await webSession();
    now += 20 * 24 * 3600 * 1000;
    const res = await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } });
    expect(res.status).toBe(200);
    expect(res.headers.getSetCookie().join()).toContain(SESSION_COOKIE);
    now += 29 * 24 * 3600 * 1000;
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } })).status).toBe(200);
    now += 31 * 24 * 3600 * 1000;
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } })).status).toBe(401);
  });

  it('rotates the token on refresh', async () => {
    const cookie = await webSession();
    const res = await call('/api/auth/refresh', { method: 'POST', cookies: { [SESSION_COOKIE]: cookie } });
    const next = cookiesOf(res)[SESSION_COOKIE];
    expect(next).toBeTruthy();
    expect(next).not.toBe(cookie);
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } })).status).toBe(401);
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: next } })).status).toBe(200);
  });

  it('signs out this device, or everywhere', async () => {
    google.as({ subject: 'g-1' });
    const a = await webSession();
    const b = await webSession();
    const out = await call('/api/auth/signout', { method: 'POST', cookies: { [SESSION_COOKIE]: a } });
    expect(cookiesOf(out)[SESSION_COOKIE]).toBe('');
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: a } })).status).toBe(401);
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: b } })).status).toBe(200);
    const c = await webSession();
    await call('/api/auth/signout?all=1', { method: 'POST', cookies: { [SESSION_COOKIE]: c } });
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: b } })).status).toBe(401);
  });

  it('refuses cookie-authenticated changes from other sites', async () => {
    const cookie = await webSession();
    const res = await call('/api/account', { method: 'DELETE', cookies: { [SESSION_COOKIE]: cookie }, origin: 'https://evil.example' });
    expect(res.status).toBe(403);
    expect((await call('/api/account', { cookies: { [SESSION_COOKIE]: cookie } })).status).toBe(200);
  });
});

describe('export and deletion', () => {
  it('exports everything stored about the user', async () => {
    google.as({ subject: 'g-1', email: 'chopper@example.com', emailVerified: true, name: 'Chopper' });
    const cookie = await webSession();
    const res = await call('/api/account/export', { cookies: { [SESSION_COOKIE]: cookie } });
    expect(res.headers.get('Content-Disposition')).toContain('logposedeck-account-2026-12-08.json');
    const data = await res.json() as Record<string, unknown>;
    expect(data).toMatchObject({
      exportedAt: '2026-12-08T00:00:00.000Z',
      account: { displayName: 'Chopper', email: 'chopper@example.com', createdAt: '2026-12-08T00:00:00.000Z' },
      signInMethods: [{ provider: 'google', providerUserId: 'g-1', email: 'chopper@example.com', emailVerified: true }],
      sessions: [{ platform: 'web' }],
    });
    expect(JSON.stringify(data)).not.toContain(cookie);
  });

  it('deletes the account and all its data', async () => {
    google.as({ subject: 'g-1', email: 'jinbe@example.com', emailVerified: true });
    discord.as({ subject: 'd-1', email: 'jinbe@example.com', emailVerified: true });
    const cookie = await webSession('google');
    await webSession('discord');
    await call('/api/auth/link-ticket', { method: 'POST', cookies: { [SESSION_COOKIE]: cookie } });
    const res = await call('/api/account', { method: 'DELETE', cookies: { [SESSION_COOKIE]: cookie } });
    expect(res.status).toBe(200);
    expect(cookiesOf(res)[SESSION_COOKIE]).toBe('');
    for (const table of ['users', 'identities', 'sessions', 'login_codes']) {
      expect(db.raw.prepare(`SELECT COUNT(*) AS n FROM ${table}`).get()).toEqual({ n: 0 });
    }
    // Signing in again starts a new, empty account.
    const again = await account(await webSession('google'));
    expect(again.identities).toHaveLength(1);
  });

  it('needs a session', async () => {
    for (const [path, method] of [['/api/account', 'GET'], ['/api/account', 'DELETE'], ['/api/account/export', 'GET'], ['/api/auth/link-ticket', 'POST']]) {
      expect((await call(path, { method })).status).toBe(401);
    }
    expect((await call('/api/account', { bearer: 'made-up' })).status).toBe(401);
  });
});

describe('rate limiting', () => {
  it(`allows ${AUTH_RATE_LIMIT} auth requests per IP per 10 minutes`, async () => {
    for (let i = 0; i < AUTH_RATE_LIMIT; i++) {
      expect((await call('/api/auth/token', { method: 'POST', body: {}, ip: '1.2.3.4' })).status).toBe(400);
    }
    const limited = await call('/api/auth/token', { method: 'POST', body: {}, ip: '1.2.3.4' });
    expect(limited.status).toBe(429);
    expect(limited.headers.get('Retry-After')).toBeTruthy();
    expect((await call('/api/auth/google/start', { ip: '1.2.3.4' })).headers.get('Location')).toContain('auth_error=rate_limited');
    expect((await call('/api/auth/token', { method: 'POST', body: {}, ip: '5.6.7.8' })).status).toBe(400);
    now += 10 * 60 * 1000;
    expect((await call('/api/auth/token', { method: 'POST', body: {}, ip: '1.2.3.4' })).status).toBe(400);
  });
});
