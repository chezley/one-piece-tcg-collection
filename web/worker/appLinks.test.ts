import { describe, expect, it } from 'vitest';
import { appleAppSiteAssociation, assetLinks, handleAppLinks } from './appLinks';

const PRINT = Array.from({ length: 32 }, (_, i) => i.toString(16).padStart(2, '0')).join(':');
const get = (path: string, env = {}) => handleAppLinks(new Request(`https://logposedeck.com${path}`), env);

describe('scanner app links', () => {
  it('sends /scan to the website scanner', () => {
    for (const path of ['/scan', '/scan/']) {
      const res = get(path)!;
      expect(res.status).toBe(302);
      expect(res.headers.get('Location')).toBe('https://logposedeck.com/#/scan');
    }
    const stage = handleAppLinks(new Request('https://testing.logposedeck.com/scan'), {})!;
    expect(stage.headers.get('Location')).toBe('https://testing.logposedeck.com/#/scan');
  });

  it('sends friend links to My games, which offers to add them', () => {
    for (const path of ['/friend/K7QM2XPA', '/friend/K7QM2XPA/']) {
      const res = get(path)!;
      expect(res.status).toBe(302);
      expect(res.headers.get('Location')).toBe('https://logposedeck.com/#/games?friend=K7QM2XPA');
    }
    expect(get('/friend/')).toBeNull();
    expect(get('/friend/a/b')).toBeNull();
  });

  it('leaves other paths to the assets', () => {
    expect(get('/')).toBeNull();
    expect(get('/scanner')).toBeNull();
    expect(get('/api/me')).toBeNull();
  });

  it('serves apple-app-site-association once the Team ID is set', async () => {
    expect(get('/.well-known/apple-app-site-association')!.status).toBe(404);
    const res = get('/.well-known/apple-app-site-association', { APPLE_TEAM_ID: 'ABCDE12345' })!;
    expect(res.headers.get('Content-Type')).toBe('application/json');
    expect(await res.json()).toEqual({
      applinks: { details: [{ appIDs: ['ABCDE12345.com.chezley.onepiecetcg'], components: [{ '/': '/scan' }, { '/': '/friend/*' }] }] },
    });
    expect(appleAppSiteAssociation({ APPLE_TEAM_ID: 'T', APPLE_APP_ID: 'x.y' })).toMatchObject({
      applinks: { details: [{ appIDs: ['T.x.y'] }] },
    });
  });

  it('serves assetlinks.json once a valid fingerprint is set', async () => {
    expect(get('/.well-known/assetlinks.json')!.status).toBe(404);
    expect(assetLinks({ ANDROID_CERT_SHA256: 'not-a-fingerprint' })).toBeNull();
    const res = get('/.well-known/assetlinks.json', { ANDROID_CERT_SHA256: ` ${PRINT} , bad` })!;
    expect(await res.json()).toEqual([
      {
        relation: ['delegate_permission/common.handle_all_urls'],
        target: { namespace: 'android_app', package_name: 'com.logposedeck.android', sha256_cert_fingerprints: [PRINT.toUpperCase()] },
      },
    ]);
  });
});
