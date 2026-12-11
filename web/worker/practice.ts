// The practice statistics API (ticket #168): /api/practice/result and /api/practice/stats.
// Anonymous: the apps send a kind of hand (a bucket, see web/src/lib/practice.ts → handBucket),
// Keep or Mulligan, and the round's grade; we keep running totals per bucket only.
// Works without accounts: it needs the stage's D1 database and nothing else.
// Clients: web/src/lib/practiceStats.ts, OnePieceTCG/OnePieceTCG/Practice/PracticeStatsClient.swift,
// android/app/src/main/java/com/chezley/onepiecetcg/data/remote/PracticeStatsClient.kt.

import { rateLimit, type Db } from './db';

/** Same as BUCKET_PATTERN in web/src/lib/practice.ts (practice.test.ts checks they match). */
export const BUCKET_PATTERN = /^[A-Z0-9]{1,8}-\d{3}:[fs]:l[0-4]:c[0-3]:b[0-2]$/;
/** Requests per IP per 10 minutes on /api/practice/* (a round takes far longer than 20 seconds). */
export const PRACTICE_RATE_LIMIT = 30;
const RATE_WINDOW = 10 * 60 * 1000;

interface StatsRow { kept: number; mulliganed: number; kept_total: number; mulliganed_total: number }

const headers = { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' };
const json = (data: unknown, status = 200, extra: Record<string, string> = {}) =>
  new Response(JSON.stringify(data), { status, headers: { ...headers, ...extra } });
const error = (code: string, status: number, extra?: Record<string, string>) => json({ error: code }, status, extra);

async function stats(db: Db, bucket: string) {
  const row = await db.prepare('SELECT kept, mulliganed, kept_total, mulliganed_total FROM practice_stats WHERE bucket = ?')
    .bind(bucket).first<StatsRow>();
  return {
    bucket,
    kept: row?.kept ?? 0,
    mulliganed: row?.mulliganed ?? 0,
    keptTotal: row?.kept_total ?? 0,
    mulliganedTotal: row?.mulliganed_total ?? 0,
  };
}

export async function handlePractice(request: Request, deps: { db: Db; now: () => number }): Promise<Response> {
  const { db } = deps;
  const now = deps.now();
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, '');
  const method = request.method.toUpperCase();
  const ip = request.headers.get('CF-Connecting-IP') ?? 'unknown';

  if (!(await rateLimit(db, `practice:${ip}`, PRACTICE_RATE_LIMIT, RATE_WINDOW, now))) {
    return error('rate_limited', 429, { 'Retry-After': String(Math.ceil((RATE_WINDOW - (now % RATE_WINDOW)) / 1000)) });
  }

  if (path === '/api/practice/stats' && method === 'GET') {
    const bucket = url.searchParams.get('bucket') ?? '';
    if (!BUCKET_PATTERN.test(bucket)) return error('bad_request', 400);
    return json(await stats(db, bucket));
  }

  if (path === '/api/practice/result' && method === 'POST') {
    let body: Record<string, unknown> = {};
    try {
      const parsed = await request.json();
      if (parsed && typeof parsed === 'object') body = parsed as Record<string, unknown>;
    } catch {
      // handled below
    }
    const { bucket, choice, total } = body;
    if (typeof bucket !== 'string' || !BUCKET_PATTERN.test(bucket)) return error('bad_request', 400);
    if (choice !== 'keep' && choice !== 'mulligan') return error('bad_request', 400);
    if (typeof total !== 'number' || !Number.isInteger(total) || total < 0 || total > 100) return error('bad_request', 400);
    const kept = choice === 'keep' ? 1 : 0;
    await db.prepare(
      `INSERT INTO practice_stats (bucket, kept, mulliganed, kept_total, mulliganed_total, updated_at) VALUES (?, ?, ?, ?, ?, ?)
       ON CONFLICT(bucket) DO UPDATE SET kept = kept + excluded.kept, mulliganed = mulliganed + excluded.mulliganed,
         kept_total = kept_total + excluded.kept_total, mulliganed_total = mulliganed_total + excluded.mulliganed_total,
         updated_at = excluded.updated_at`,
    ).bind(bucket, kept, 1 - kept, kept * total, (1 - kept) * total, now).run();
    return json(await stats(db, bucket));
  }

  return error('not_found', 404);
}
