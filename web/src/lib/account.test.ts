import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  AUTH_ERROR_FALLBACK, AUTH_PROVIDERS, accountTitle, authErrorMessage, canRemoveIdentity, linkableProviders,
  parseAuthResult, providerName, signInLabel, startPath, type AccountInfo, type LinkedIdentity,
} from './account';

// Same cases as OnePieceTCGTests/AccountTests.swift.
const id = (provider: LinkedIdentity['provider']): LinkedIdentity => ({ provider, email: null, createdAt: '2026-12-08T00:00:00.000Z' });

describe('account', () => {
  it('offers Apple, Google and Discord, in that order', () => {
    expect(AUTH_PROVIDERS.map((p) => p.id)).toEqual(['apple', 'google', 'discord']);
    expect(providerName('google')).toBe('Google');
    expect(providerName('github')).toBe('github');
  });

  it('labels sign-in buttons, and buttons that add a sign-in method', () => {
    expect(signInLabel('google')).toBe('Sign in with Google');
    expect(signInLabel('discord')).toBe('Sign in with Discord');
    expect(signInLabel('apple', true)).toBe('Continue with Apple');
    expect(signInLabel('discord', true)).toBe('Continue with Discord');
  });

  it('reads sign-in results from the website and the iOS callback', () => {
    expect(parseAuthResult('?signed_in=google')).toEqual({ kind: 'signedIn', provider: 'google' });
    expect(parseAuthResult('linked=discord')).toEqual({ kind: 'linked', provider: 'discord' });
    expect(parseAuthResult('code=abc-123')).toEqual({ kind: 'code', code: 'abc-123' });
    expect(parseAuthResult('auth_error=cancelled')).toEqual({ kind: 'error', code: 'cancelled', message: 'Sign-in was cancelled.' });
    expect(parseAuthResult('error=identity_in_use')).toEqual({ kind: 'error', code: 'identity_in_use', message: 'That sign-in method already belongs to another account.' });
    expect(parseAuthResult('signed_in=github')).toBeNull();
    expect(parseAuthResult('tab=decks')).toBeNull();
    expect(parseAuthResult('')).toBeNull();
  });

  it('explains every error, with a fallback', () => {
    expect(authErrorMessage('last_identity')).toContain('only sign-in method');
    expect(authErrorMessage('rate_limited')).toContain('Too many attempts');
    expect(authErrorMessage('something_new')).toBe(AUTH_ERROR_FALLBACK);
  });

  it('has a message for every error the server sends back to a sign-in or account action', () => {
    const read = (f: string) => readFileSync(fileURLToPath(new URL(`../../worker/${f}`, import.meta.url)), 'utf8');
    const server = read('api.ts') + read('db.ts');
    const codes = new Set([...server.matchAll(/(?:finishError|AccountError)\('([a-z_]+)'/g)].map((m) => m[1]));
    codes.delete('failed');
    codes.delete('not_found');
    expect([...codes].sort()).toEqual(['expired', 'identity_in_use', 'last_identity', 'rate_limited', 'unavailable']);
    for (const code of codes) expect(authErrorMessage(code)).not.toBe(AUTH_ERROR_FALLBACK);
  });

  it('builds sign-in start paths', () => {
    expect(startPath('google')).toBe('/api/auth/google/start');
    expect(startPath('discord', { ticket: 't1' })).toBe('/api/auth/discord/start?ticket=t1');
    expect(startPath('apple', { platform: 'ios', challenge: 'ch', ticket: 't2' })).toBe('/api/auth/apple/start?platform=ios&challenge=ch&ticket=t2');
  });

  it('never lets the last sign-in method be removed', () => {
    expect(canRemoveIdentity([id('google')], 'google')).toBe(false);
    expect(canRemoveIdentity([id('google'), id('apple')], 'google')).toBe(true);
    expect(canRemoveIdentity([id('google'), id('apple')], 'discord')).toBe(false);
  });

  it('offers to add the methods the account does not have yet', () => {
    expect(linkableProviders(['discord', 'google', 'apple'], [id('google')])).toEqual(['apple', 'discord']);
    expect(linkableProviders(['google'], [id('google')])).toEqual([]);
  });

  it('names the account by name, then email', () => {
    const a: AccountInfo = { user: { id: 'u', displayName: 'Nami', email: 'nami@example.com', createdAt: '' }, identities: [] };
    expect(accountTitle(a)).toBe('Nami');
    expect(accountTitle({ ...a, user: { ...a.user, displayName: ' ' } })).toBe('nami@example.com');
    expect(accountTitle({ ...a, user: { ...a.user, displayName: null, email: null } })).toBe('Your account');
  });
});
