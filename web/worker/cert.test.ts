import { describe, expect, it } from 'vitest';
import { CERT_RATE_LIMIT, FOUND_TTL, MISSING_TTL, fromPsa, handleCert, psaGrade, type CertCache } from './cert';
import { testDb } from './testing';

// Recorded in the shape of PSA's GetByCertNumber answers (api.psacard.com isn't reachable from CI).
const SHANKS = {
  PSACert: {
    CertNumber: '87654321', SpecID: 1234567, SpecNumber: 'P1', LabelType: 'LighthouseLabel', ReverseBarCode: false,
    Year: '2022', Brand: 'ONE PIECE JAPANESE ROMANCE DAWN', Category: 'TCG CARDS', CardNumber: 'OP01-120',
    Subject: 'SHANKS', Variety: 'PARALLEL', IsPSADNA: false, IsDualCert: false,
    GradeDescription: 'GEM MT 10', CardGrade: 'GEM MT 10', TotalPopulation: 512, TotalPopulationWithQualifier: 0, PopulationHigher: 0,
  },
  DNACert: {},
};
const MISSING = { IsValidRequest: true, ServerMessage: 'No data found' };

function memoryCache(): CertCache & { keys: string[] } {
  const store = new Map<string, Response>();
  return {
    keys: [],
    async match(req) { return store.get(req.url)?.clone(); },
    async put(req, res) { this.keys.push(req.url); store.set(req.url, res); },
  };
}

function psa(answer: () => Response) {
  const calls: { url: string; auth: string | null }[] = [];
  const f = (async (url: string, init?: RequestInit) => {
    calls.push({ url, auth: new Headers(init?.headers).get('Authorization') });
    return answer();
  }) as unknown as typeof fetch;
  return { f, calls };
}

const get = (path: string, ip = '1.2.3.4') => new Request(`https://logposedeck.com${path}`, { headers: { 'CF-Connecting-IP': ip } });
const ok = (body: unknown, status = 200) => () => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

describe('PSA grades', () => {
  it('reads the number from PSA’s grade text', () => {
    expect(psaGrade('GEM MT 10')).toBe(10);
    expect(psaGrade('MINT 9')).toBe(9);
    expect(psaGrade('NM-MT 8')).toBe(8);
    expect(psaGrade('NM-MT+ 8.5')).toBe(8.5);
    expect(psaGrade('MINT 9 (OC)')).toBe(9);
    expect(psaGrade('PR 1')).toBe(1);
    expect(psaGrade('AUTHENTIC')).toBeNull();
    expect(psaGrade('')).toBeNull();
  });

  it('maps a PSA answer, and none without a cert', () => {
    expect(fromPsa(SHANKS, '87654321')).toEqual({
      company: 'PSA', certNumber: '87654321', grade: 10, gradeLabel: 'GEM MT 10', year: '2022',
      brand: 'ONE PIECE JAPANESE ROMANCE DAWN', category: 'TCG CARDS', cardNumber: 'OP01-120', subject: 'SHANKS', variety: 'PARALLEL',
    });
    expect(fromPsa({ PSACert: { CertNumber: 12345678, GradeDescription: 'AUTHENTIC' } }, '12345678')).toMatchObject({ certNumber: '12345678', grade: null, variety: '' });
    expect(fromPsa(MISSING, '1')).toBeNull();
    expect(fromPsa(null, '1')).toBeNull();
  });
});

describe('/api/cert/psa/<cert>', () => {
  it('leaves other paths alone', async () => {
    expect(await handleCert(get('/api/me'), { fetch, now: Date.now })).toBeNull();
    expect((await handleCert(get('/api/cert/bgs/12345678'), { fetch, now: Date.now }))!.status).toBe(404);
  });

  it('checks the cert number and the token before calling PSA', async () => {
    const { f, calls } = psa(ok(SHANKS));
    expect((await handleCert(get('/api/cert/psa/12AB5678'), { token: 't', fetch: f, now: Date.now }))!.status).toBe(400);
    expect((await handleCert(get('/api/cert/psa/123'), { token: 't', fetch: f, now: Date.now }))!.status).toBe(400);
    const res = (await handleCert(get('/api/cert/psa/87654321'), { fetch: f, now: Date.now }))!;
    expect(res.status).toBe(503);
    expect(await res.json()).toEqual({ error: 'unavailable' });
    expect(calls).toHaveLength(0);
  });

  it('looks a cert up with the token and caches it', async () => {
    const { f, calls } = psa(ok(SHANKS));
    const cache = memoryCache();
    const deps = { token: 'secret-token', cache, fetch: f, now: Date.now };
    const res = (await handleCert(get('/api/cert/psa/87654321'), deps))!;
    expect(res.status).toBe(200);
    expect(res.headers.get('Cache-Control')).toBe(`public, max-age=${FOUND_TTL}`);
    expect(await res.json()).toMatchObject({ company: 'PSA', grade: 10, cardNumber: 'OP01-120', variety: 'PARALLEL' });
    expect(calls).toEqual([{ url: 'https://api.psacard.com/publicapi/cert/GetByCertNumber/87654321', auth: 'bearer secret-token' }]);
    // Again: from the cache, PSA isn't asked.
    const again = (await handleCert(get('/api/cert/psa/87654321/'), deps))!;
    expect(await again.json()).toMatchObject({ subject: 'SHANKS' });
    expect(calls).toHaveLength(1);
  });

  it('answers not_found for unknown certs, and caches that for a day', async () => {
    for (const answer of [ok(MISSING), ok({}, 404)]) {
      const cache = memoryCache();
      const { f } = psa(answer);
      const res = (await handleCert(get('/api/cert/psa/11111111'), { token: 't', cache, fetch: f, now: Date.now }))!;
      expect(res.status).toBe(404);
      expect(await res.json()).toEqual({ error: 'not_found' });
      expect(res.headers.get('Cache-Control')).toBe(`public, max-age=${MISSING_TTL}`);
      expect(cache.keys).toHaveLength(1);
    }
  });

  it('passes PSA failures on without caching them', async () => {
    const cases: [() => Response, number, string][] = [
      [ok({ Message: 'limit' }, 429), 429, 'rate_limited'],
      [ok({ Message: 'Authorization has been denied' }, 401), 502, 'upstream'],
      [ok({}, 500), 502, 'upstream'],
      [() => new Response('<html>', { status: 200 }), 502, 'upstream'],
      [() => { throw new Error('offline'); }, 502, 'upstream'],
    ];
    for (const [answer, status, error] of cases) {
      const cache = memoryCache();
      const { f } = psa(answer);
      const res = (await handleCert(get('/api/cert/psa/22222222'), { token: 't', cache, fetch: f, now: Date.now }))!;
      expect(res.status).toBe(status);
      expect(await res.json()).toEqual({ error });
      expect(res.headers.get('Cache-Control')).toBe('no-store');
      expect(cache.keys).toHaveLength(0);
    }
  });

  it('limits uncached lookups per IP', async () => {
    const db = testDb();
    const { f, calls } = psa(ok(SHANKS));
    const deps = { token: 't', db, fetch: f, now: () => 1_000_000 };
    for (let i = 0; i < CERT_RATE_LIMIT; i++) {
      expect((await handleCert(get(`/api/cert/psa/${10000000 + i}`), deps))!.status).toBe(200);
    }
    expect((await handleCert(get('/api/cert/psa/99999999'), deps))!.status).toBe(429);
    expect((await handleCert(get('/api/cert/psa/99999999', '5.6.7.8'), deps))!.status).toBe(200);
    expect(calls).toHaveLength(CERT_RATE_LIMIT + 1);
  });
});
