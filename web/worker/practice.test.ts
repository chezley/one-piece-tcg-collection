import { beforeEach, describe, expect, it } from 'vitest';
import { BUCKET_PATTERN as CLIENT_PATTERN } from '../src/lib/practice';
import { BUCKET_PATTERN, PRACTICE_RATE_LIMIT, handlePractice } from './practice';
import { testDb } from './testing';

const ORIGIN = 'https://logposedeck.com';
let db: ReturnType<typeof testDb>;
let now: number;
let ip = 0;

beforeEach(() => {
  db = testDb();
  now = Date.UTC(2026, 11, 10);
  ip++;
});

function call(path: string, init: { method?: string; body?: unknown; ip?: string } = {}) {
  const headers = new Headers({ 'CF-Connecting-IP': init.ip ?? `10.1.0.${ip}` });
  let body: string | undefined;
  if (init.body !== undefined) {
    body = typeof init.body === 'string' ? init.body : JSON.stringify(init.body);
    headers.set('Content-Type', 'application/json');
  }
  return handlePractice(new Request(ORIGIN + path, { method: init.method ?? 'GET', headers, body }), { db, now: () => now });
}

const post = (body: unknown, from?: string) => call('/api/practice/result', { method: 'POST', body, ip: from });
const BUCKET = 'OP01-001:f:l2:c1:b0';

describe('practice statistics API', () => {
  it('uses the same bucket format as the apps', () => {
    expect(BUCKET_PATTERN.source).toBe(CLIENT_PATTERN.source);
  });

  it('starts empty and adds up results per bucket', async () => {
    let res = await call(`/api/practice/stats?bucket=${encodeURIComponent(BUCKET)}`);
    expect(res.status).toBe(200);
    expect(res.headers.get('Cache-Control')).toBe('no-store');
    expect(await res.json()).toEqual({ bucket: BUCKET, kept: 0, mulliganed: 0, keptTotal: 0, mulliganedTotal: 0 });

    res = await post({ bucket: BUCKET, choice: 'keep', total: 90 });
    expect(await res.json()).toEqual({ bucket: BUCKET, kept: 1, mulliganed: 0, keptTotal: 90, mulliganedTotal: 0 });
    await post({ bucket: BUCKET, choice: 'keep', total: 70 }, '10.9.9.1');
    res = await post({ bucket: BUCKET, choice: 'mulligan', total: 40 }, '10.9.9.2');
    expect(await res.json()).toEqual({ bucket: BUCKET, kept: 2, mulliganed: 1, keptTotal: 160, mulliganedTotal: 40 });

    res = await call(`/api/practice/stats?bucket=${encodeURIComponent('OP01-001:s:l2:c1:b0')}`);
    expect((await res.json()).kept).toBe(0);
  });

  it('stores nothing but the totals', async () => {
    await post({ bucket: BUCKET, choice: 'keep', total: 90, deck: ['OP01-002'], user: 'someone' });
    const rows = db.raw.prepare('SELECT * FROM practice_stats').all();
    expect(rows).toEqual([{ bucket: BUCKET, kept: 1, mulliganed: 0, kept_total: 90, mulliganed_total: 0, updated_at: now }]);
  });

  it('rejects anything that is not a result', async () => {
    for (const body of [
      { bucket: 'OP01-001', choice: 'keep', total: 50 },
      { bucket: "OP01-001:f:l2:c1:b0'; DROP TABLE practice_stats; --", choice: 'keep', total: 50 },
      { bucket: 'OP01-001:f:l5:c1:b0', choice: 'keep', total: 50 },
      { bucket: BUCKET, choice: 'maybe', total: 50 },
      { bucket: BUCKET, choice: 'keep', total: 101 },
      { bucket: BUCKET, choice: 'keep', total: 12.5 },
      { bucket: BUCKET, choice: 'keep', total: '50' },
      'not json',
    ]) {
      expect((await post(body)).status).toBe(400);
    }
    expect((await call('/api/practice/stats?bucket=nope')).status).toBe(400);
    expect((await call('/api/practice/result')).status).toBe(404);
    expect(db.raw.prepare('SELECT COUNT(*) AS n FROM practice_stats').get()).toEqual({ n: 0 });
  });

  it('limits requests per IP', async () => {
    for (let i = 0; i < PRACTICE_RATE_LIMIT; i++) expect((await post({ bucket: BUCKET, choice: 'keep', total: 50 }, '10.2.0.1')).status).toBe(200);
    const res = await post({ bucket: BUCKET, choice: 'keep', total: 50 }, '10.2.0.1');
    expect(res.status).toBe(429);
    expect(res.headers.get('Retry-After')).toBeTruthy();
    expect((await post({ bucket: BUCKET, choice: 'keep', total: 50 }, '10.2.0.2')).status).toBe(200);
  });
});
