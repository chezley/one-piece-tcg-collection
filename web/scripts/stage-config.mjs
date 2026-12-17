// Adds the stage's D1 database to wrangler.jsonc before a deploy (run by .github/workflows/deploy.yml).
//
//   node scripts/stage-config.mjs <stage>      stage: develop | testing | staging | production
//
// Also binds the OAuth keys and the PSA token from the Cloudflare Secrets Store (STORE_SECRETS, as STORE_<NAME>) when
// SECRETS_STORE_ID (the store's ID, from the dashboard's Secrets Store page) is set; see
// web/worker/secrets.ts.
//
// Reads D1_DATABASE_ID (the database's UUID, from `npx wrangler d1 create optcg-<stage>`). When it is
// empty, no database is bound and the stage deploys with accounts off. Rewrites wrangler.jsonc in place as
// plain JSON (comments dropped), which is fine in CI's throwaway checkout. Prints "bound" or "unbound".
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/** JSONC → JSON: drops // and /* *\/ comments outside strings, and trailing commas. */
export function stripJsonc(text) {
  let out = '';
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (c === '"') {
      let j = i + 1;
      while (j < text.length && text[j] !== '"') j += text[j] === '\\' ? 2 : 1;
      out += text.slice(i, j + 1);
      i = j;
    } else if (c === '/' && text[i + 1] === '/') {
      while (i < text.length && text[i] !== '\n') i++;
      out += '\n';
    } else if (c === '/' && text[i + 1] === '*') {
      i = text.indexOf('*/', i + 2) + 1;
    } else {
      out += c;
    }
  }
  return out.replace(/,(\s*[}\]])/g, '$1');
}

/** Keep in step with STORE_SECRETS in web/worker/secrets.ts. */
export const STORE_SECRETS = [
  'GOOGLE_CLIENT_ID', 'GOOGLE_CLIENT_SECRET',
  'DISCORD_CLIENT_ID', 'DISCORD_CLIENT_SECRET',
  'APPLE_TEAM_ID', 'APPLE_KEY_ID', 'APPLE_SERVICES_ID', 'APPLE_PRIVATE_KEY',
  'PSA_API_TOKEN',
];

/** Binds every shared key from the Secrets Store to the stage (not inherited by envs, so per stage). */
export function bindSecretsStore(config, stage, storeId) {
  const target = stage === 'production' ? config : config.env?.[stage];
  if (!target) throw new Error(`Unknown stage ${stage}`);
  target.secrets_store_secrets = STORE_SECRETS.map((name) => ({ binding: `STORE_${name}`, store_id: storeId, secret_name: name }));
  return config;
}

export function bindDatabase(config, stage, databaseId) {
  const binding = { binding: 'DB', database_name: stage === 'production' ? 'optcg' : `optcg-${stage}`, database_id: databaseId, migrations_dir: 'migrations' };
  const target = stage === 'production' ? config : config.env?.[stage];
  if (!target) throw new Error(`Unknown stage ${stage}`);
  target.d1_databases = [binding];
  return config;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const stage = process.argv[2];
  const id = (process.env.D1_DATABASE_ID ?? '').trim();
  const storeId = (process.env.SECRETS_STORE_ID ?? '').trim();
  if (!['develop', 'testing', 'staging', 'production'].includes(stage)) throw new Error('usage: stage-config.mjs develop|testing|staging|production');
  const path = fileURLToPath(new URL('../wrangler.jsonc', import.meta.url));
  let config = JSON.parse(stripJsonc(readFileSync(path, 'utf8')));
  if (id) config = bindDatabase(config, stage, id);
  if (storeId) config = bindSecretsStore(config, stage, storeId);
  if (id || storeId) writeFileSync(path, JSON.stringify(config, null, 2) + '\n');
  console.error(storeId ? 'OAuth keys: from the Secrets Store' : 'OAuth keys: per-Worker secrets only (no SECRETS_STORE_ID)');
  // stdout says whether D1 is bound (deploy.yml then applies migrations).
  console.log(id ? 'bound' : 'unbound');
}
