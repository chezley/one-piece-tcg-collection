// The website's side of the accounts API (web/worker/api.ts). The session is an HttpOnly cookie
// the browser sends by itself; this module never sees the token.
// iOS: OnePieceTCG/OnePieceTCG/Account/AccountService.swift.
import { useCallback, useEffect, useState } from 'react';
import { startPath, type AccountInfo, type AuthProvider } from '../lib/account';

export interface AuthConfig {
  accounts: boolean;
  providers: AuthProvider[];
}

export class ApiError extends Error {
  constructor(public code: string, public status: number) {
    super(code);
  }
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch(path, { credentials: 'same-origin', ...init, headers: { Accept: 'application/json', ...init.headers } });
  const body = await res.json().catch(() => ({})) as T & { error?: string };
  if (!res.ok) throw new ApiError(body.error ?? 'failed', res.status);
  return body;
}

const post = <T>(path: string, method = 'POST') => api<T>(path, { method });

/** Fired on window when this page signs out or deletes the account (sync stops, state/sync.ts). */
export const ACCOUNT_CHANGED = 'lpd:account-changed';
const announce = <T>(p: Promise<T>) => p.finally(() => window.dispatchEvent(new Event(ACCOUNT_CHANGED)));

export const accountApi = {
  config: () => api<AuthConfig>('/api/auth/config'),
  me: () => api<AccountInfo>('/api/account'),
  signOut: (everywhere = false) => announce(post<{ ok: true }>(`/api/auth/signout${everywhere ? '?all=1' : ''}`)),
  removeIdentity: (provider: AuthProvider) => post<{ ok: true }>(`/api/account/identities/${provider}`, 'DELETE'),
  deleteAccount: () => announce(post<{ ok: true }>('/api/account', 'DELETE')),
  linkTicket: () => post<{ ticket: string }>('/api/auth/link-ticket'),
  exportUrl: '/api/account/export',
};

/** Leaves the page for the provider's sign-in. It comes back to #/settings. */
export function signIn(provider: AuthProvider) {
  window.location.assign(startPath(provider));
}

/** Adds another sign-in method to the signed-in account. */
export async function linkProvider(provider: AuthProvider) {
  const { ticket } = await accountApi.linkTicket();
  window.location.assign(startPath(provider, { ticket }));
}

export type AccountState =
  | { status: 'loading' }
  | { status: 'unavailable' }
  | { status: 'signedOut'; config: AuthConfig }
  | { status: 'signedIn'; config: AuthConfig; account: AccountInfo };

/** Whether accounts are on, and who is signed in. Signed-out (or offline) is a normal state. */
export function useAccount() {
  const [state, setState] = useState<AccountState>({ status: 'loading' });

  const reload = useCallback(async () => {
    let config: AuthConfig;
    try {
      config = await accountApi.config();
    } catch {
      setState({ status: 'unavailable' });
      return;
    }
    if (!config.accounts || config.providers.length === 0) {
      setState({ status: 'unavailable' });
      return;
    }
    try {
      setState({ status: 'signedIn', config, account: await accountApi.me() });
    } catch {
      setState({ status: 'signedOut', config });
    }
  }, []);

  useEffect(() => {
    void reload();
  }, [reload]);

  return { state, reload };
}
