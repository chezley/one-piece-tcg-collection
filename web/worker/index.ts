// Entry point of the stage Workers (web/wrangler.jsonc). /api/* runs here (the accounts API, api.ts,
// the anonymous practice statistics, practice.ts, and the graded-card cert lookup, cert.ts);
// /scan, /friend/<CODE> and the app-link files in /.well-known (appLinks.ts: the scanner's QR
// hand-off and friend invite links / QR codes);
// everything else is the static website in dist/, served by the assets binding.

import { accountsUnavailable, handleApi } from './api';
import { handleAppLinks } from './appLinks';
import { handleCert, type CertCache } from './cert';
import { handlePractice } from './practice';
import { configuredProviders, makeNativeApple, makeProviders } from './providers';
import { resolveSecrets } from './secrets';
import type { Env } from './env';

export default {
  async fetch(request: Request, rawEnv: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === '/scan' || url.pathname === '/scan/' || url.pathname.startsWith('/friend/')) {
      return handleAppLinks(request, rawEnv) ?? rawEnv.ASSETS.fetch(request);
    }
    if (url.pathname.startsWith('/.well-known/') || url.pathname === '/apple-app-site-association') {
      // The Team ID may live in the Secrets Store (it's shared with Sign in with Apple).
      return handleAppLinks(request, await resolveSecrets(rawEnv)) ?? rawEnv.ASSETS.fetch(request);
    }
    if (!url.pathname.startsWith('/api/')) return rawEnv.ASSETS.fetch(request);
    if (url.pathname.startsWith('/api/practice/')) {
      // Needs only the database, not sign-in.
      if (!rawEnv.DB) return accountsUnavailable(request);
      return handlePractice(request, { db: rawEnv.DB, now: Date.now }).catch((e) => {
        console.error('Practice API error', e);
        return new Response(JSON.stringify({ error: 'server_error' }), { status: 500, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } });
      });
    }
    const env = await resolveSecrets(rawEnv);
    if (url.pathname.startsWith('/api/cert/')) {
      // Needs only the PSA token (the database, when there is one, rate-limits it).
      const cache = (globalThis as { caches?: { default?: CertCache } }).caches?.default ?? null;
      return (await handleCert(request, { token: env.PSA_API_TOKEN?.trim(), cache, db: env.DB, fetch: (...a) => fetch(...a), now: Date.now }).catch((e) => {
        console.error('Cert API error', e);
        return new Response(JSON.stringify({ error: 'server_error' }), { status: 500, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } });
      }))!;
    }
    if (!env.DB || configuredProviders(env).length === 0) return accountsUnavailable(request);
    const origin = env.AUTH_ORIGIN || url.origin;
    try {
      return await handleApi(request, {
        db: env.DB,
        providers: makeProviders(env, origin),
        nativeApple: makeNativeApple(env),
        origin,
        now: Date.now,
      });
    } catch (e) {
      console.error('API error', e);
      return new Response(JSON.stringify({ error: 'server_error' }), { status: 500, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } });
    }
  },
};
