import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { PageHeader } from '../components/ui';
import { ProviderLogo } from '../components/ProviderLogo';
import { BackButton } from './CardPage';
import {
  AUTH_PROVIDERS, accountTitle, authErrorMessage, canRemoveIdentity, linkableProviders, parseAuthResult, providerName, signInLabel,
  type AuthProvider,
} from '../lib/account';
import { APP_NAME } from '../lib/legal';
import { ApiError, accountApi, linkProvider, signIn, useAccount, type AccountState } from '../state/account';
import { firstSyncMessage, lastSyncedText } from '../lib/sync';
import { useStore } from '../state/Store';

const errorText = (e: unknown) => authErrorMessage(e instanceof ApiError ? e.code : 'failed');

/** The message for a sign-in that just came back to the page (…?signed_in=google), once. */
function useAuthResultMessage(): [string | null, (m: string | null) => void, boolean] {
  const { search, pathname } = useLocation();
  const navigate = useNavigate();
  const [message, setMessage] = useState<string | null>(null);
  const [isError, setIsError] = useState(false);
  useEffect(() => {
    const result = parseAuthResult(search);
    if (!result || result.kind === 'code') return;
    setIsError(result.kind === 'error');
    setMessage(result.kind === 'error' ? result.message
      : result.kind === 'linked' ? `${providerName(result.provider)} sign-in added.`
        : `Signed in with ${providerName(result.provider)}.`);
    navigate(pathname, { replace: true });
  }, [search, pathname, navigate]);
  return [message, (m) => { setIsError(false); setMessage(m); }, isError];
}

/** Settings → Account: sign in, or who is signed in, a link to the account page and Sign out. */
export function AccountPanel() {
  const { state, reload } = useAccount();
  const [message, setMessage, isError] = useAuthResultMessage();
  const [error, setError] = useState<string | null>(null);
  const signOut = async () => {
    setError(null);
    try {
      await accountApi.signOut();
      setMessage('Signed out.');
      await reload();
    } catch (e) {
      setError(errorText(e));
    }
  };
  if (state.status === 'loading' || state.status === 'unavailable') {
    return message ? <section className="panel"><h2>Account</h2><p className={isError ? 'error-text' : 'notice'} role="status">{message}</p></section> : null;
  }
  return (
    <section className="panel">
      <h2>Account</h2>
      {state.status === 'signedOut' ? (
        <>
          <p className="muted small">
            Signing in is optional: everything works without an account, and your collection and decks stay in this browser.
            Sign in to sync your collection, decks, logged games, binder art and marketplace settings with the iOS and Android apps and your other browsers.
          </p>
          <SignInButtons providers={AUTH_PROVIDERS.map((p) => p.id).filter((p) => state.config.providers.includes(p))} onPress={signIn} />
        </>
      ) : (
        <>
          <div className="row">
            <span>Signed in as <strong>{accountTitle(state.account)}</strong></span>
            <span className="muted">{state.account.identities.map((i) => providerName(i.provider)).join(', ')}</span>
          </div>
          <SyncRows />
          <div className="link-rows">
            <Link to="/account" className="row link-row">
              <span>Manage account</span>
              <span className="muted">Sign-in methods, export, delete ›</span>
            </Link>
          </div>
          <div className="button-row">
            <button type="button" className="btn" onClick={() => void signOut()}>Sign out</button>
          </div>
        </>
      )}
      {(error || message) && <p className={error || isError ? 'error-text' : 'notice'} role="status">{error ?? message}</p>}
    </section>
  );
}

/** Sync status, Sync now, the first-sync question and the backup kept before it (state/sync.ts). */
function SyncRows() {
  const { sync } = useStore();
  const { status } = sync;
  const [, tick] = useState(0);
  useEffect(() => {
    const t = setInterval(() => tick((n) => n + 1), 30_000);
    return () => clearInterval(t);
  }, []);

  const downloadBackup = () => {
    if (!sync.backup) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(sync.backup, null, 2)], { type: 'application/json' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = `logposedeck-before-sync-${sync.backup.exportedAt.slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  if (status.state === 'off') return null;
  if (status.state === 'paused') {
    return <p className="notice small" role="status">Sync is paused: data saved in this browser couldn’t be read (see the notice above). Download it, then reload the page.</p>;
  }
  if (status.state === 'confirm') {
    return (
      <div className="recovery-notice" role="alertdialog" aria-label="Merge with your account">
        <p><strong>Merge this browser with your account?</strong></p>
        <p className="small">{firstSyncMessage(status.preview, 'This browser')}</p>
        <div className="recovery-actions">
          <button type="button" className="btn primary" onClick={sync.confirmFirstSync}>Merge and sync</button>
          <button type="button" className="btn" onClick={sync.declineFirstSync}>Not now</button>
        </div>
      </div>
    );
  }
  const line = status.state === 'syncing' ? 'Syncing…'
    : status.state === 'offline' ? 'Offline: changes will upload when you’re back online'
      : status.error ?? lastSyncedText(status.syncedAt, Date.now());
  return (
    <>
      <div className="row">
        <span>Sync</span>
        <span className={status.state === 'error' ? 'error-text small' : 'muted small'} role="status">{line}</span>
        <button type="button" className="btn small" disabled={status.state === 'syncing'} onClick={sync.syncNow}>Sync now</button>
      </div>
      {sync.backup && (
        <p className="muted small">
          This browser’s data from before its first sync is kept as a backup.{' '}
          <button type="button" className="link-button" onClick={downloadBackup}>Download it</button>
        </p>
      )}
    </>
  );
}

/** One branded button per sign-in method (Apple, Google, Discord), as on iOS. With `linking` they
 * add a method to the signed-in account. */
function SignInButtons({ providers, onPress, linking = false }: {
  providers: AuthProvider[]; onPress: (p: AuthProvider) => void; linking?: boolean;
}) {
  return (
    <div className="signin-buttons">
      {providers.map((p) => (
        <button key={p} type="button" className={`signin-btn signin-${p}`} onClick={() => onPress(p)}>
          <ProviderLogo provider={p} />
          <span>{signInLabel(p, linking)}</span>
        </button>
      ))}
    </div>
  );
}

/** #/account: linked sign-in methods, export, sign out, delete. */
export function AccountPage() {
  const { state, reload } = useAccount();
  const navigate = useNavigate();
  const [message, setMessage, isError] = useAuthResultMessage();
  const [error, setError] = useState<string | null>(null);

  const run = async (action: () => Promise<unknown>, done?: string) => {
    setError(null);
    try {
      await action();
      if (done) setMessage(done);
      await reload();
    } catch (e) {
      setError(errorText(e));
    }
  };

  if (state.status !== 'signedIn') return <AccountFallback state={state} />;
  const { account, config } = state;
  const addable = linkableProviders(config.providers, account.identities);

  const remove = (p: AuthProvider) => {
    if (window.confirm(`Stop signing in with ${providerName(p)}?`)) void run(() => accountApi.removeIdentity(p), `${providerName(p)} sign-in removed.`);
  };
  const signOut = async (everywhere: boolean) => {
    await run(() => accountApi.signOut(everywhere));
    navigate('/settings');
  };
  const deleteAccount = async () => {
    if (!window.confirm(`Delete your ${APP_NAME} account? This deletes everything stored with it and can't be undone. Your collection and decks in this browser are kept.`)) return;
    await run(() => accountApi.deleteAccount());
    navigate('/settings');
  };

  return (
    <div className="page narrow">
      <PageHeader title="Account" back={<BackButton />} />
      <section className="panel">
        <h2>{accountTitle(account)}</h2>
        {account.user.email && <div className="row"><span>Email</span><span className="muted">{account.user.email}</span></div>}
        <div className="row"><span>Member since</span><span className="muted">{account.user.createdAt.slice(0, 10)}</span></div>
      </section>
      <section className="panel">
        <h2>Linked sign-in methods</h2>
        <p className="muted small">Sign in with any of these. Methods that share a verified email are linked automatically.</p>
        {account.identities.map((i) => (
          <div key={i.provider} className="row">
            <span>{providerName(i.provider)}{i.email && <span className="muted small"> · {i.email}</span>}</span>
            <button type="button" className="btn small danger" disabled={!canRemoveIdentity(account.identities, i.provider)}
              title={canRemoveIdentity(account.identities, i.provider) ? undefined : authErrorMessage('last_identity')}
              onClick={() => remove(i.provider)}>Remove</button>
          </div>
        ))}
        {addable.length > 0 && <SignInButtons providers={addable} linking onPress={(p) => void run(() => linkProvider(p))} />}
      </section>
      <section className="panel">
        <h2>Your account data</h2>
        <p className="muted small">Download everything we store about your account (a JSON file), sign out, or delete the account and all its data.</p>
        <div className="button-row">
          <a className="btn" href={accountApi.exportUrl} download>Export account data</a>
          <button type="button" className="btn" onClick={() => void signOut(false)}>Sign out</button>
          <button type="button" className="btn" onClick={() => void signOut(true)}>Sign out everywhere</button>
          <button type="button" className="btn danger" onClick={() => void deleteAccount()}>Delete account</button>
        </div>
      </section>
      {(error || message) && <p className={error || isError ? 'error-text' : 'notice'} role="status">{error ?? message}</p>}
    </div>
  );
}

function AccountFallback({ state }: { state: AccountState }) {
  return (
    <div className="page narrow">
      <PageHeader title="Account" back={<BackButton />} />
      <section className="panel">
        <p className="muted">
          {state.status === 'loading' ? 'Loading…' : state.status === 'unavailable' ? authErrorMessage('unavailable') : 'You’re signed out.'}
        </p>
        {state.status !== 'loading' && <Link to="/settings" className="btn">Back to Settings</Link>}
      </section>
    </div>
  );
}
