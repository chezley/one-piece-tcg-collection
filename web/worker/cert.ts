// Graded-card cert lookup (ticket #211): GET /api/cert/psa/<cert number>.
//
// After the scanner reads a PSA slab's label (src/lib/cardScan.ts), the website and the iOS and
// Android apps ask this endpoint for the cert's details. It calls PSA's Public API
// (https://api.psacard.com/publicapi/cert/GetByCertNumber/<cert>) with the owner's access token,
// PSA_API_TOKEN (Cloudflare Secrets Store or a per-Worker secret, see secrets.ts), so the apps never
// hold the token. Answers are cached (Cache API) because PSA allows only about 100 calls a day on
// the free plan: a cert that was found for 30 days (a cert never changes card; a regrade gets a new
// cert), one that wasn't for a day. Per IP, at most CERT_RATE_LIMIT uncached lookups per 10 minutes
// when the stage has a database.
//
// Only PSA has a public API. Beckett (BGS), CGC, TAG and ARS slabs are read from the label alone.
//
// Response (JSON, see src/lib/certLookup.ts, which parses it on the website and is ported to
// CertLookup.swift and CertLookup.kt):
//   200 { company: 'PSA', certNumber, grade, gradeLabel, year, brand, category, cardNumber, subject, variety }
//       grade: 1–10 in halves, or null (e.g. "AUTHENTIC"); the other fields are strings ('' when PSA has none).
//   400 { error: 'bad_cert' }      not 7 to 12 digits
//   404 { error: 'not_found' }     PSA has no such cert
//   429 { error: 'rate_limited' }  this IP, or PSA's daily limit
//   502 { error: 'upstream' }      PSA failed or answered something unreadable
//   503 { error: 'unavailable' }   no PSA_API_TOKEN on this stage

import { rateLimit, type Db } from './db';

export const PSA_API = 'https://api.psacard.com/publicapi';
/** Uncached lookups per IP per 10 minutes. */
export const CERT_RATE_LIMIT = 20;
const RATE_WINDOW = 10 * 60 * 1000;
export const FOUND_TTL = 30 * 24 * 3600;
export const MISSING_TTL = 24 * 3600;
const CERT = /^[0-9]{7,12}$/;
/** Where answers are kept in the Cache API (a key only, never fetched). */
const CACHE_ORIGIN = 'https://psa-cert.cache.logposedeck.internal';

export interface CertInfo {
  company: 'PSA';
  certNumber: string;
  grade: number | null;
  gradeLabel: string;
  year: string;
  brand: string;
  category: string;
  cardNumber: string;
  subject: string;
  variety: string;
}

/** The part of the Cache API this module uses (caches.default in the Worker). */
export interface CertCache {
  match(request: Request): Promise<Response | undefined>;
  put(request: Request, response: Response): Promise<void>;
}

export interface CertDeps {
  token?: string;
  cache?: CertCache | null;
  db?: Db;
  fetch: typeof fetch;
  now: () => number;
}

/**
 * PSA's grade text ("GEM MT 10", "NM-MT 8", "MINT 9 (OC)", "NM-MT+ 8.5") as a number; null when
 * there's none ("AUTHENTIC", ""). Same rule as psaGradeValue in src/lib/certLookup.ts.
 */
export function psaGrade(text: string): number | null {
  const m = /(?<![0-9.])(10|[1-9])(?:\.([05]))?(?![0-9])/.exec(text.toUpperCase().replace(/\([^)]*\)/g, ' '));
  if (!m) return null;
  return Number(m[1]) + (m[2] === '5' ? 0.5 : 0);
}

const str = (v: unknown) => (typeof v === 'string' ? v.trim() : typeof v === 'number' ? String(v) : '');

/** PSA's GetByCertNumber answer as a CertInfo; null when it holds no cert (an unknown number). */
export function fromPsa(body: unknown, certNumber: string): CertInfo | null {
  const cert = (body as { PSACert?: Record<string, unknown> } | null)?.PSACert;
  if (!cert || typeof cert !== 'object') return null;
  const gradeLabel = str(cert.CardGrade) || str(cert.GradeDescription);
  return {
    company: 'PSA',
    certNumber: str(cert.CertNumber) || certNumber,
    grade: psaGrade(gradeLabel),
    gradeLabel,
    year: str(cert.Year),
    brand: str(cert.Brand),
    category: str(cert.Category),
    cardNumber: str(cert.CardNumber),
    subject: str(cert.Subject),
    variety: str(cert.Variety),
  };
}

const json = (data: unknown, status: number, maxAge = 0) =>
  new Response(JSON.stringify(data), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': maxAge > 0 ? `public, max-age=${maxAge}` : 'no-store',
    },
  });

/** Handles /api/cert/*; null for any other path. */
export async function handleCert(request: Request, deps: CertDeps): Promise<Response | null> {
  const url = new URL(request.url);
  const m = url.pathname.match(/^\/api\/cert\/psa\/([^/]*)\/?$/);
  if (!url.pathname.startsWith('/api/cert/')) return null;
  if (!m) return json({ error: 'not_found' }, 404);
  if (request.method !== 'GET') return json({ error: 'method_not_allowed' }, 405);
  const cert = m[1];
  if (!CERT.test(cert)) return json({ error: 'bad_cert' }, 400);
  if (!deps.token) return json({ error: 'unavailable' }, 503);

  const key = new Request(`${CACHE_ORIGIN}/psa/${cert}`);
  const cached = await deps.cache?.match(key).catch(() => undefined);
  if (cached) return cached;

  if (deps.db) {
    const ip = request.headers.get('CF-Connecting-IP') ?? 'unknown';
    if (!(await rateLimit(deps.db, `cert:${ip}`, CERT_RATE_LIMIT, RATE_WINDOW, deps.now()))) {
      return json({ error: 'rate_limited' }, 429);
    }
  }

  let res: Response;
  try {
    res = await deps.fetch(`${PSA_API}/cert/GetByCertNumber/${cert}`, {
      headers: { Authorization: `bearer ${deps.token}`, Accept: 'application/json' },
    });
  } catch (e) {
    console.error('PSA lookup failed', e);
    return json({ error: 'upstream' }, 502);
  }
  if (res.status === 429) return json({ error: 'rate_limited' }, 429);
  if (res.status === 404) return remember(deps, key, json({ error: 'not_found' }, 404, MISSING_TTL));
  if (!res.ok) {
    // 401/403/500: a bad or expired token (PSA answers 500 for that too) or PSA itself.
    console.error('PSA lookup answered', res.status);
    return json({ error: 'upstream' }, 502);
  }
  const body: unknown = await res.json().catch(() => undefined);
  if (body === undefined) return json({ error: 'upstream' }, 502);
  const info = fromPsa(body, cert);
  // PSA answers 200 without a PSACert (IsValidRequest / ServerMessage "No data found") for unknown certs.
  if (!info) return remember(deps, key, json({ error: 'not_found' }, 404, MISSING_TTL));
  return remember(deps, key, json(info, 200, FOUND_TTL));
}

async function remember(deps: CertDeps, key: Request, response: Response): Promise<Response> {
  await deps.cache?.put(key, response.clone()).catch(() => undefined);
  return response;
}
