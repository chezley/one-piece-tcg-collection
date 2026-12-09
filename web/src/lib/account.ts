// Accounts on the client: sign-in methods, results of a sign-in, error messages, and which
// sign-in methods can be added or removed. The server is web/worker/api.ts.
// Port: OnePieceTCG/OnePieceTCG/Account/Account.swift. Change them together; account.test.ts
// and AccountTests.swift have the same cases.

export type AuthProvider = 'apple' | 'google' | 'discord';

/** Sign-in methods, in the order the apps show them. */
export const AUTH_PROVIDERS: { id: AuthProvider; name: string }[] = [
  { id: 'apple', name: 'Apple' },
  { id: 'google', name: 'Google' },
  { id: 'discord', name: 'Discord' },
];

/** Where the iOS app reaches the API (the website itself uses its own origin). */
export const API_ORIGIN = 'https://logposedeck.com';
/** The iOS app's sign-in callback: logposedeck://auth?… */
export const IOS_CALLBACK_SCHEME = 'logposedeck';

export interface LinkedIdentity {
  provider: AuthProvider;
  email: string | null;
  createdAt: string;
}

export interface AccountInfo {
  user: { id: string; displayName: string | null; email: string | null; createdAt: string };
  identities: LinkedIdentity[];
}

/** What the server told the app at the end of a sign-in. */
export type AuthResult =
  | { kind: 'signedIn'; provider: AuthProvider }
  | { kind: 'linked'; provider: AuthProvider }
  | { kind: 'code'; code: string }
  | { kind: 'error'; code: string; message: string };

export const AUTH_ERRORS: Record<string, string> = {
  cancelled: 'Sign-in was cancelled.',
  expired: 'That sign-in took too long or was already used. Please try again.',
  identity_in_use: 'That sign-in method already belongs to another account.',
  last_identity: 'You can’t remove your only sign-in method. Add another one first, or delete your account.',
  rate_limited: 'Too many attempts. Please wait a few minutes and try again.',
  unavailable: 'Accounts aren’t available right now. Everything else keeps working without one.',
  unauthorized: 'You’ve been signed out. Please sign in again.',
};
export const AUTH_ERROR_FALLBACK = 'Sign-in didn’t work. Please try again.';

export function authErrorMessage(code: string): string {
  return AUTH_ERRORS[code] ?? AUTH_ERROR_FALLBACK;
}

export function providerName(provider: string): string {
  return AUTH_PROVIDERS.find((p) => p.id === provider)?.name ?? provider;
}

/** A sign-in button's label: "Sign in with Google", or "Continue with Google" when adding a
 * sign-in method to an account (the wordings Google's and Apple's button guidelines allow). */
export function signInLabel(provider: AuthProvider, linking = false): string {
  return `${linking ? 'Continue' : 'Sign in'} with ${providerName(provider)}`;
}

function asProvider(value: string | null): AuthProvider | null {
  return AUTH_PROVIDERS.some((p) => p.id === value) ? (value as AuthProvider) : null;
}

/**
 * Reads the result of a sign-in from the query the server returned with: the website's
 * `#/settings?signed_in=google`, or the iOS app's `logposedeck://auth?code=…`. Null when the
 * query is about something else.
 */
export function parseAuthResult(query: string): AuthResult | null {
  const q = new URLSearchParams(query.startsWith('?') ? query.slice(1) : query);
  const error = q.get('auth_error') ?? q.get('error');
  if (error) return { kind: 'error', code: error, message: authErrorMessage(error) };
  const linked = asProvider(q.get('linked'));
  if (linked) return { kind: 'linked', provider: linked };
  const signedIn = asProvider(q.get('signed_in'));
  if (signedIn) return { kind: 'signedIn', provider: signedIn };
  const code = q.get('code');
  if (code) return { kind: 'code', code };
  return null;
}

/** The path that starts a sign-in (or, with a ticket, links another method to the account). */
export function startPath(provider: AuthProvider, opts: { platform?: 'web' | 'ios'; challenge?: string; ticket?: string } = {}): string {
  const q = new URLSearchParams();
  if (opts.platform === 'ios') q.set('platform', 'ios');
  if (opts.challenge) q.set('challenge', opts.challenge);
  if (opts.ticket) q.set('ticket', opts.ticket);
  const s = q.toString();
  return `/api/auth/${provider}/start${s ? `?${s}` : ''}`;
}

/** A sign-in method can be removed only while another one is left. */
export function canRemoveIdentity(identities: LinkedIdentity[], provider: AuthProvider): boolean {
  return identities.length > 1 && identities.some((i) => i.provider === provider);
}

/** Methods the server offers that the account doesn't have yet, in display order. */
export function linkableProviders(available: AuthProvider[], identities: LinkedIdentity[]): AuthProvider[] {
  return AUTH_PROVIDERS.map((p) => p.id).filter((p) => available.includes(p) && !identities.some((i) => i.provider === p));
}

/** How the account is named in Settings: its name, else its email, else a plain label. */
export function accountTitle(account: AccountInfo): string {
  return account.user.displayName?.trim() || account.user.email || 'Your account';
}
