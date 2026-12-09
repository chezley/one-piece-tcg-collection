// Test helpers: a D1 stand-in on node:sqlite with the real migrations, and fake providers.
import { readdirSync, readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import { fileURLToPath } from 'node:url';
import type { Db, Provider, ProviderIdentity, Stmt } from './db';
import type { AuthProvider } from './providers';

export function testDb(): Db & { raw: DatabaseSync } {
  const raw = new DatabaseSync(':memory:');
  raw.exec('PRAGMA foreign_keys = ON');
  const dir = fileURLToPath(new URL('../migrations/', import.meta.url));
  for (const f of readdirSync(dir).filter((f) => f.endsWith('.sql')).sort()) raw.exec(readFileSync(dir + f, 'utf8'));

  const stmt = (sql: string, values: unknown[] = []): Stmt & { exec(): unknown } => ({
    bind: (...v: unknown[]) => stmt(sql, v),
    async first<T>() { return (raw.prepare(sql).get(...(values as never[])) as T) ?? null; },
    async all<T>() { return { results: raw.prepare(sql).all(...(values as never[])) as T[] }; },
    async run() { return raw.prepare(sql).run(...(values as never[])); },
    exec() { return raw.prepare(sql).run(...(values as never[])); },
  });
  return {
    raw,
    prepare: (sql) => stmt(sql),
    async batch(list) {
      raw.exec('BEGIN');
      try {
        const out = list.map((s) => (s as ReturnType<typeof stmt>).exec());
        raw.exec('COMMIT');
        return out;
      } catch (e) {
        raw.exec('ROLLBACK');
        throw e;
      }
    },
  };
}

/** A provider whose next sign-in is whoever `as()` says, recording what it was asked. */
export function fakeProvider(provider: Provider) {
  let next: Omit<ProviderIdentity, 'provider'> = { subject: `${provider}-1`, email: null, emailVerified: false, name: null };
  const calls: { code: string; verifier: string; nonce: string }[] = [];
  const p: AuthProvider & { as(id: Partial<ProviderIdentity>): void; calls: typeof calls; fail: boolean } = {
    fail: false,
    calls,
    as(id) { next = { ...next, ...id }; },
    authorizationURL(state, verifier, nonce) {
      const u = new URL(`https://${provider}.example/authorize`);
      u.searchParams.set('state', state);
      u.searchParams.set('verifier', verifier);
      u.searchParams.set('nonce', nonce);
      return u;
    },
    async exchange(code, verifier, nonce) {
      calls.push({ code, verifier, nonce });
      if (p.fail) throw new Error('exchange failed');
      return { provider, ...next };
    },
  };
  return p;
}
