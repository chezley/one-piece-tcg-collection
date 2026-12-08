import { describe, expect, it } from 'vitest';
import { base64url, pemToPkcs8, randomToken, s256, safeEqual, sha256Hex } from './crypto';
import { configuredProviders, makeNativeApple, makeProviders } from './providers';
import type { Env } from './env';

async function applePem() {
  const key = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign']);
  const der = new Uint8Array(await crypto.subtle.exportKey('pkcs8', key.privateKey));
  return `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...der)).replace(/(.{64})/g, '$1\n')}\n-----END PRIVATE KEY-----\n`;
}

const base = { ASSETS: { fetch: async () => new Response() } } as Env;

describe('providers', () => {
  it('turns a provider on only when all of its settings are present', () => {
    expect(configuredProviders(base)).toEqual([]);
    expect(configuredProviders({ ...base, GOOGLE_CLIENT_ID: 'id' })).toEqual([]);
    expect(configuredProviders({ ...base, GOOGLE_CLIENT_ID: 'id', GOOGLE_CLIENT_SECRET: 's', DISCORD_CLIENT_ID: 'd', DISCORD_CLIENT_SECRET: 's' })).toEqual(['google', 'discord']);
    expect(makeNativeApple(base)).toBeNull();
  });

  it('builds authorization URLs with state, PKCE and nonce', async () => {
    const env: Env = {
      ...base,
      APPLE_TEAM_ID: 'TEAM', APPLE_KEY_ID: 'KEY', APPLE_PRIVATE_KEY: await applePem(), APPLE_SERVICES_ID: 'com.logposedeck.web',
      GOOGLE_CLIENT_ID: 'gid', GOOGLE_CLIENT_SECRET: 'gs', DISCORD_CLIENT_ID: 'did', DISCORD_CLIENT_SECRET: 'ds',
    };
    const p = makeProviders(env, 'https://logposedeck.com');
    const apple = p.apple!.authorizationURL('st', 'verifier', 'nn');
    expect(apple.origin).toBe('https://appleid.apple.com');
    expect(Object.fromEntries(apple.searchParams)).toMatchObject({
      client_id: 'com.logposedeck.web', state: 'st', nonce: 'nn', response_mode: 'form_post', scope: 'name email',
      redirect_uri: 'https://logposedeck.com/api/auth/apple/callback',
    });
    const google = p.google!.authorizationURL('st', 'verifier', 'nn');
    expect(Object.fromEntries(google.searchParams)).toMatchObject({
      client_id: 'gid', state: 'st', nonce: 'nn', code_challenge: await s256('verifier'), code_challenge_method: 'S256',
      redirect_uri: 'https://logposedeck.com/api/auth/google/callback',
    });
    expect(google.searchParams.get('scope')).toBe('openid email profile');
    const discord = p.discord!.authorizationURL('st', 'verifier', 'nn');
    expect(discord.host).toBe('discord.com');
    expect(discord.searchParams.get('code_challenge')).toBe(await s256('verifier'));
    expect(discord.searchParams.get('scope')).toBe('identify email');
    expect(makeNativeApple(env)).not.toBeNull();
  });
});

describe('crypto helpers', () => {
  it('makes long, unique, URL-safe tokens', () => {
    const a = randomToken();
    expect(a).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(randomToken()).not.toBe(a);
  });

  it('hashes like the PKCE spec (RFC 7636 appendix B)', async () => {
    expect(await s256('dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk')).toBe('E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM');
    expect(await sha256Hex('abc')).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
    expect(base64url(new Uint8Array([251, 255]))).toBe('-_8');
    expect(safeEqual('abc', 'abc')).toBe(true);
    expect(safeEqual('abc', 'abd')).toBe(false);
    expect(pemToPkcs8('-----BEGIN PRIVATE KEY-----\nAAEC\n-----END PRIVATE KEY-----')).toEqual(new Uint8Array([0, 1, 2]));
  });
});
