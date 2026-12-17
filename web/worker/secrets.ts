// OAuth keys and the PSA token (cert.ts) can come from two places:
// - Cloudflare Secrets Store (shared by all stages, edited once in the dashboard). deploy.yml binds
//   each key below as STORE_<NAME> when the GitHub variable SECRETS_STORE_ID is set
//   (scripts/stage-config.mjs);
// - a per-Worker secret <NAME> (Workers → <worker> → Settings → Variables and Secrets).
// The Secrets Store wins when it has the key. The binding names differ from the secret names so a
// Worker can have both while moving from one to the other.

import type { Env } from './env';

/** Keys shared through the Secrets Store. Keep in step with STORE_SECRETS in scripts/stage-config.mjs. */
export const STORE_SECRETS = [
  'GOOGLE_CLIENT_ID', 'GOOGLE_CLIENT_SECRET',
  'DISCORD_CLIENT_ID', 'DISCORD_CLIENT_SECRET',
  'APPLE_TEAM_ID', 'APPLE_KEY_ID', 'APPLE_SERVICES_ID', 'APPLE_PRIVATE_KEY',
  'PSA_API_TOKEN',
] as const;
export type StoreSecretName = (typeof STORE_SECRETS)[number];

/** A Secrets Store binding: get() resolves the value, or throws when the store has no such secret. */
export interface StoreSecret {
  get(): Promise<string>;
}

/** The env with every key resolved to a plain string: the Secrets Store's value, else the Worker's own. */
export async function resolveSecrets(env: Env): Promise<Env> {
  const resolved: Env = { ...env };
  await Promise.all(STORE_SECRETS.map(async (name) => {
    const binding = env[`STORE_${name}`];
    if (!binding) return;
    try {
      const value = (await binding.get()).trim();
      if (value) resolved[name] = value;
    } catch {
      // Not in the store (yet): keep the per-Worker secret, if any.
    }
  }));
  return resolved;
}
