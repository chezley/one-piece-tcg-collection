// Entry point of the stage Workers (web/wrangler.jsonc). /api/* runs here (the accounts API, api.ts);
// everything else is the static website in dist/, served by the assets binding.

import { accountsUnavailable, handleApi } from './api';
import { configuredProviders, makeNativeApple, makeProviders } from './providers';
import { resolveSecrets } from './secrets';
import type { Env } from './env';

export default {
  async fetch(request: Request, rawEnv: Env): Promise<Response> {
    const url = new URL(request.url);
    if (!url.pathname.startsWith('/api/')) return rawEnv.ASSETS.fetch(request);
    const env = await resolveSecrets(rawEnv);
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
