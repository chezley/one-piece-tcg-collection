import { describe, expect, it } from 'vitest';
// @ts-expect-error: plain .mjs script, no types
import { STORE_SECRETS as DEPLOY_SECRETS, bindSecretsStore, stripJsonc } from '../scripts/stage-config.mjs';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { STORE_SECRETS, resolveSecrets } from './secrets';
import { configuredProviders } from './providers';
import type { Env } from './env';

const base = { ASSETS: { fetch: async () => new Response() } } as Env;
const store = (value: string) => ({ get: async () => value });
const missing = { get: async (): Promise<string> => { throw new Error('not found'); } };

describe('OAuth keys from the Secrets Store', () => {
  it('prefers the Secrets Store, then the Worker’s own secret', async () => {
    const env = await resolveSecrets({
      ...base,
      GOOGLE_CLIENT_ID: 'worker-id', GOOGLE_CLIENT_SECRET: 'worker-secret',
      STORE_GOOGLE_CLIENT_ID: store('store-id'),
      STORE_GOOGLE_CLIENT_SECRET: missing,
      STORE_DISCORD_CLIENT_ID: store('  '),
    });
    expect(env.GOOGLE_CLIENT_ID).toBe('store-id');
    expect(env.GOOGLE_CLIENT_SECRET).toBe('worker-secret');
    expect(env.DISCORD_CLIENT_ID).toBeUndefined();
    expect(configuredProviders(env)).toEqual(['google']);
  });

  it('turns providers on from the store alone', async () => {
    const all = Object.fromEntries(STORE_SECRETS.map((n) => [`STORE_${n}`, store(`v-${n}`)]));
    const env = await resolveSecrets({ ...base, ...all });
    expect(configuredProviders(env)).toEqual(['apple', 'google', 'discord']);
    expect(env.APPLE_PRIVATE_KEY).toBe('v-APPLE_PRIVATE_KEY');
  });

  it('binds the same keys at deploy, on every stage', () => {
    expect(DEPLOY_SECRETS).toEqual([...STORE_SECRETS]);
    const config = JSON.parse(stripJsonc(readFileSync(fileURLToPath(new URL('../wrangler.jsonc', import.meta.url)), 'utf8')));
    for (const stage of ['develop', 'testing', 'staging', 'production']) bindSecretsStore(config, stage, 'store-1');
    for (const target of [config, config.env.develop, config.env.testing, config.env.staging]) {
      expect(target.secrets_store_secrets).toHaveLength(9);
      expect(target.secrets_store_secrets[0]).toEqual({ binding: 'STORE_GOOGLE_CLIENT_ID', store_id: 'store-1', secret_name: 'GOOGLE_CLIENT_ID' });
    }
  });
});
