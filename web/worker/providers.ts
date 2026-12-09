// Apple, Google and Discord sign-in, built on Arctic (OAuth 2.0 / OpenID Connect clients that run on
// Workers: https://arcticjs.dev) and jose (ID-token signature checks against each provider's keys).
// The API (api.ts) only sees the AuthProvider interface, so tests swap in fakes.

import { Apple, Discord, Google } from 'arctic';
import { createRemoteJWKSet, jwtVerify, type JWTPayload } from 'jose';
import { pemToPkcs8, sha256Hex } from './crypto';
import type { Provider, ProviderIdentity } from './db';
import type { Env } from './env';

export interface AuthProvider {
  /** Where to send the browser. `codeVerifier` is the PKCE verifier (ignored by Apple). */
  authorizationURL(state: string, codeVerifier: string, nonce: string): URL;
  /** Swaps the callback's code for the person's identity. `form` is Apple's form_post body. */
  exchange(code: string, codeVerifier: string, nonce: string, form?: URLSearchParams): Promise<ProviderIdentity>;
}

export interface NativeAppleVerifier {
  /** Checks an identity token from Sign in with Apple on iOS (audience: the app's bundle ID). */
  verify(identityToken: string, nonce: string, name?: string | null): Promise<ProviderIdentity>;
}

const appleJWKS = createRemoteJWKSet(new URL('https://appleid.apple.com/auth/keys'));
const googleJWKS = createRemoteJWKSet(new URL('https://www.googleapis.com/oauth2/v3/certs'));

/** The iOS app's bundle ID: the audience of identity tokens from native Sign in with Apple. */
export const DEFAULT_APPLE_APP_ID = 'com.chezley.onepiecetcg';

export function configuredProviders(env: Env): Provider[] {
  const out: Provider[] = [];
  if (env.APPLE_TEAM_ID && env.APPLE_KEY_ID && env.APPLE_PRIVATE_KEY && env.APPLE_SERVICES_ID) out.push('apple');
  if (env.GOOGLE_CLIENT_ID && env.GOOGLE_CLIENT_SECRET) out.push('google');
  if (env.DISCORD_CLIENT_ID && env.DISCORD_CLIENT_SECRET) out.push('discord');
  return out;
}

const truthy = (v: unknown) => v === true || v === 'true';

async function verifyIdToken(token: string, jwks: typeof appleJWKS, issuer: string[], audience: string[], nonce: string): Promise<JWTPayload> {
  const { payload } = await jwtVerify(token, jwks, { issuer, audience, clockTolerance: 60 });
  if (payload.nonce !== nonce) throw new Error('ID token nonce mismatch');
  if (!payload.sub) throw new Error('ID token has no subject');
  return payload;
}

/** Apple's name arrives once, on first sign-in, in the form_post `user` field. */
export function appleName(form?: URLSearchParams): string | null {
  try {
    const user = JSON.parse(form?.get('user') ?? 'null') as { name?: { firstName?: string; lastName?: string } } | null;
    const name = [user?.name?.firstName, user?.name?.lastName].filter(Boolean).join(' ').trim();
    return name || null;
  } catch {
    return null;
  }
}

export function makeProviders(env: Env, origin: string): Partial<Record<Provider, AuthProvider>> {
  const redirect = (p: Provider) => `${origin}/api/auth/${p}/callback`;
  const enabled = new Set(configuredProviders(env));
  const out: Partial<Record<Provider, AuthProvider>> = {};

  if (enabled.has('apple')) {
    const apple = new Apple(env.APPLE_SERVICES_ID!, env.APPLE_TEAM_ID!, env.APPLE_KEY_ID!, pemToPkcs8(env.APPLE_PRIVATE_KEY!), redirect('apple'));
    out.apple = {
      authorizationURL(state, _verifier, nonce) {
        const url = apple.createAuthorizationURL(state, ['name', 'email']);
        url.searchParams.set('response_mode', 'form_post'); // required by Apple when asking for name / email
        url.searchParams.set('nonce', nonce);
        return url;
      },
      async exchange(code, _verifier, nonce, form) {
        // Arctic signs a fresh ES256 client secret from the .p8 key for every request, so there
        // is no long-lived client secret to rotate every 6 months.
        const tokens = await apple.validateAuthorizationCode(code);
        const claims = await verifyIdToken(tokens.idToken(), appleJWKS, ['https://appleid.apple.com'], [env.APPLE_SERVICES_ID!], nonce);
        return { provider: 'apple', subject: claims.sub!, email: (claims.email as string) ?? null, emailVerified: truthy(claims.email_verified), name: appleName(form) };
      },
    };
  }

  if (enabled.has('google')) {
    const google = new Google(env.GOOGLE_CLIENT_ID!, env.GOOGLE_CLIENT_SECRET!, redirect('google'));
    out.google = {
      authorizationURL(state, verifier, nonce) {
        const url = google.createAuthorizationURL(state, verifier, ['openid', 'email', 'profile']);
        url.searchParams.set('nonce', nonce);
        url.searchParams.set('prompt', 'select_account');
        return url;
      },
      async exchange(code, verifier, nonce) {
        const tokens = await google.validateAuthorizationCode(code, verifier);
        const claims = await verifyIdToken(tokens.idToken(), googleJWKS, ['https://accounts.google.com', 'accounts.google.com'], [env.GOOGLE_CLIENT_ID!], nonce);
        return { provider: 'google', subject: claims.sub!, email: (claims.email as string) ?? null, emailVerified: truthy(claims.email_verified), name: (claims.name as string) ?? null };
      },
    };
  }

  if (enabled.has('discord')) {
    const discord = new Discord(env.DISCORD_CLIENT_ID!, env.DISCORD_CLIENT_SECRET!, redirect('discord'));
    out.discord = {
      authorizationURL(state, verifier) {
        return discord.createAuthorizationURL(state, verifier, ['identify', 'email']);
      },
      async exchange(code, verifier) {
        const tokens = await discord.validateAuthorizationCode(code, verifier);
        const res = await fetch('https://discord.com/api/v10/users/@me', { headers: { Authorization: `Bearer ${tokens.accessToken()}` } });
        if (!res.ok) throw new Error(`Discord user lookup failed: ${res.status}`);
        const u = await res.json() as { id: string; username: string; global_name?: string | null; email?: string | null; verified?: boolean };
        return { provider: 'discord', subject: u.id, email: u.email ?? null, emailVerified: !!u.verified, name: u.global_name || u.username };
      },
    };
  }
  return out;
}

export function makeNativeApple(env: Env): NativeAppleVerifier | null {
  if (!configuredProviders(env).includes('apple')) return null;
  const audience = [env.APPLE_APP_ID || DEFAULT_APPLE_APP_ID];
  return {
    async verify(identityToken, nonce, name) {
      // The app passes SHA-256(nonce) to Apple, so the token carries the hash; we get the raw nonce.
      const claims = await verifyIdToken(identityToken, appleJWKS, ['https://appleid.apple.com'], audience, await sha256Hex(nonce));
      return { provider: 'apple', subject: claims.sub!, email: (claims.email as string) ?? null, emailVerified: truthy(claims.email_verified), name: name?.trim() || null };
    },
  };
}
