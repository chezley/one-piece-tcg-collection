// Adds the stage's D1 database to wrangler.jsonc before a deploy (run by .github/workflows/deploy.yml).
//
//   node scripts/stage-config.mjs <stage>      stage: testing | staging | production
//
// Reads D1_DATABASE_ID (the database's UUID, from `npx wrangler d1 create optcg-<stage>`). When it is
// empty, nothing changes and the stage deploys with accounts off. Rewrites wrangler.jsonc in place as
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
  if (!['testing', 'staging', 'production'].includes(stage)) throw new Error('usage: stage-config.mjs testing|staging|production');
  if (!id) {
    console.log('unbound');
  } else {
    const path = fileURLToPath(new URL('../wrangler.jsonc', import.meta.url));
    const config = bindDatabase(JSON.parse(stripJsonc(readFileSync(path, 'utf8'))), stage, id);
    writeFileSync(path, JSON.stringify(config, null, 2) + '\n');
    console.log('bound');
  }
}
