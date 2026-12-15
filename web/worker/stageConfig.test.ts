import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
// @ts-expect-error: plain .mjs script, no types
import { bindDatabase, stripJsonc } from '../scripts/stage-config.mjs';

const wrangler = readFileSync(fileURLToPath(new URL('../wrangler.jsonc', import.meta.url)), 'utf8');

describe('stage config (deploy.yml)', () => {
  it('reads wrangler.jsonc, keeping // inside strings', () => {
    const config = JSON.parse(stripJsonc(wrangler));
    expect(config.$schema).toMatch(/^https:\/\/unpkg\.com\//);
    expect(config.main).toBe('worker/index.ts');
    for (const c of [config, config.env.develop, config.env.testing, config.env.staging]) {
      expect(c.assets).toEqual({ directory: './dist', binding: 'ASSETS', run_worker_first: ['/api/*'] });
    }
    expect(stripJsonc('{"a": 1, /* x */ "b": [2,],}')).toBe('{"a": 1,  "b": [2]}');
  });

  it('binds each stage to its own database', () => {
    const config = JSON.parse(stripJsonc(wrangler));
    bindDatabase(config, 'testing', 'id-t');
    bindDatabase(config, 'production', 'id-p');
    expect(config.env.testing.d1_databases).toEqual([{ binding: 'DB', database_name: 'optcg-testing', database_id: 'id-t', migrations_dir: 'migrations' }]);
    expect(config.d1_databases[0].database_id).toBe('id-p');
    expect(config.env.staging.d1_databases).toBeUndefined();
    expect(() => bindDatabase(config, 'nope', 'x')).toThrow();
  });
});

describe('production config', () => {
  it('sends sign-ins back to the main address on Production only', () => {
    const config = JSON.parse(stripJsonc(wrangler));
    expect(config.vars).toEqual({ AUTH_ORIGIN: 'https://logposedeck.com' });
    expect(config.env.testing.vars).toBeUndefined();
    expect(config.env.staging.vars).toBeUndefined();
  });
});
