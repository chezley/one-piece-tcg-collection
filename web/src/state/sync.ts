// The website's side of sync across devices (ticket #133): talks to /api/sync/* (web/worker/sync.ts)
// and runs the merge logic in lib/sync.ts. Used by the Store (Store.tsx), which owns the data.
// iOS: OnePieceTCG/OnePieceTCG/Sync/SyncService.swift; Android: data/sync/SyncManager.kt.
//
// - Syncs while signed in: on load, a few seconds after every change, when the page comes back
//   to the front or online, and every few minutes while it is open.
// - Offline first: this browser's data is always the one shown and saved; what differs from the
//   last sync uploads next time (lib/sync.ts keeps the last-synced copy of each document).
// - The first sync with an account asks first when both this browser and the account have data
//   (they are merged, never overwritten) and keeps a backup of this browser's data.

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { BACKUP_APP_ID, type Backup } from '../lib/backup';
import {
  emptySyncState, runSync, sameData,
  type FirstSyncPreview, type PushResult, type RemoteDoc, type SyncApi, type SyncData, type SyncState,
} from '../lib/sync';
import { ACCOUNT_CHANGED, ApiError, accountApi, api } from './account';
import { load, save } from './storage';

export const SYNC_KEYS = {
  state: 'optcg.sync.v1',
  syncedAt: 'optcg.syncedAt.v1',
  /** This browser's data from just before its first sync with an account. */
  backup: 'optcg.syncBackup.v1',
} as const;

const CHANGE_DELAY = 2_000;
const REFRESH_EVERY = 5 * 60_000;

const postJson = <T>(path: string, body: unknown) =>
  api<T>(path, { method: 'POST', body: JSON.stringify(body), headers: { 'Content-Type': 'application/json' } });

export const syncApi: SyncApi = {
  pull: async (known) => (await postJson<{ docs: RemoteDoc[] }>('/api/sync/pull', { known })).docs,
  push: async (changes) => (await postJson<{ results: PushResult[] }>('/api/sync/push', { changes })).results,
};

export type SyncStatus =
  /** Signed out, or accounts are off. */
  | { state: 'off' }
  /** Saved data couldn't be read at startup: syncing now would upload an empty collection. */
  | { state: 'paused' }
  /** First sync: waiting for the user to agree to merge. */
  | { state: 'confirm'; preview: FirstSyncPreview }
  | { state: 'syncing' | 'idle' | 'offline' | 'error'; syncedAt: number | null; error?: string };

export interface SyncControl {
  status: SyncStatus;
  syncNow: () => void;
  confirmFirstSync: () => void;
  /** Leaves the first sync for later (sync stays off until confirmed). */
  declineFirstSync: () => void;
  /** This browser's data from before its first sync, if one was kept. */
  backup: Backup | null;
}

function loadState(): SyncState {
  const s = load<SyncState | null>(SYNC_KEYS.state, null);
  return s && typeof s === 'object' && s.docs && typeof s.docs === 'object' ? s : emptySyncState();
}

export interface CloudSyncInput {
  data: SyncData;
  /** Replaces whichever parts differ. */
  apply: (data: SyncData) => void;
  /** False when saved data couldn't be read (see migrate.ts). */
  writable: boolean;
}

export function useCloudSync({ data, apply, writable }: CloudSyncInput): SyncControl {
  const [userId, setUserId] = useState<string | null>(null);
  const [status, setStatus] = useState<SyncStatus>({ state: 'off' });
  const [backup, setBackup] = useState<Backup | null>(() => load<Backup | null>(SYNC_KEYS.backup, null));
  const dataRef = useRef(data);
  dataRef.current = data;
  const applyRef = useRef(apply);
  applyRef.current = apply;
  const applied = useRef<SyncData | null>(null);
  const running = useRef(false);
  const again = useRef(false);
  const declined = useRef(false);

  // Who is signed in. Signed out, offline or accounts off: no sync.
  useEffect(() => {
    let cancelled = false;
    const check = async () => {
      try {
        const config = await accountApi.config();
        const me = config.accounts ? await accountApi.me() : null;
        if (!cancelled) setUserId(me?.user.id ?? null);
      } catch {
        if (!cancelled) setUserId(null);
      }
    };
    void check();
    window.addEventListener(ACCOUNT_CHANGED, check);
    return () => {
      cancelled = true;
      window.removeEventListener(ACCOUNT_CHANGED, check);
    };
  }, []);

  const run = useCallback(async (confirmed = false) => {
    if (!userId || !writable) return;
    if (declined.current && !confirmed) return;
    if (running.current) {
      again.current = true;
      return;
    }
    running.current = true;
    const syncedAt = load<number | null>(SYNC_KEYS.syncedAt, null);
    setStatus({ state: 'syncing', syncedAt });
    try {
      const outcome = await runSync(syncApi, {
        read: () => dataRef.current,
        write: (next) => {
          applied.current = next;
          applyRef.current(next);
          dataRef.current = next;
        },
        saveState: (state) => save(SYNC_KEYS.state, state),
        beforeFirstSync: (local) => {
          const snapshot: Backup = {
            app: BACKUP_APP_ID, version: __APP_VERSION__, exportedAt: new Date().toISOString(),
            collection: local.collection, decks: local.decks, games: local.games,
          };
          if (Object.keys(local.binderArt).length) snapshot.binderArt = local.binderArt;
          save(SYNC_KEYS.backup, snapshot);
          setBackup(snapshot);
        },
      }, loadState(), userId, confirmed);
      if (outcome.kind === 'confirm') {
        setStatus({ state: 'confirm', preview: outcome.preview });
        return;
      }
      const now = Date.now();
      save(SYNC_KEYS.syncedAt, now);
      setStatus({ state: 'idle', syncedAt: now });
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) {
        setUserId(null);
      } else if (e instanceof ApiError) {
        setStatus({ state: 'error', syncedAt, error: e.code === 'too_large' || e.code === 'too_many_docs' ? 'Your data is too large to sync.' : 'Sync didn’t work. It will try again.' });
      } else {
        setStatus({ state: 'offline', syncedAt });
      }
    } finally {
      running.current = false;
      if (again.current) {
        again.current = false;
        setTimeout(() => void run(), 0);
      }
    }
  }, [userId, writable]);

  useEffect(() => {
    if (!userId) setStatus({ state: 'off' });
    else if (!writable) setStatus({ state: 'paused' });
    else void run();
  }, [userId, writable, run]);

  // A few seconds after each change made here (not after applying what a sync brought).
  useEffect(() => {
    if (applied.current && sameData(applied.current, data)) return;
    const t = setTimeout(() => void run(), CHANGE_DELAY);
    return () => clearTimeout(t);
  }, [data, run]);

  useEffect(() => {
    const onVisible = () => document.visibilityState === 'visible' && void run();
    const onOnline = () => void run();
    const timer = setInterval(() => document.visibilityState === 'visible' && void run(), REFRESH_EVERY);
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('online', onOnline);
    return () => {
      clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('online', onOnline);
    };
  }, [run]);

  return useMemo<SyncControl>(() => ({
    status,
    backup,
    syncNow: () => {
      declined.current = false;
      void run();
    },
    confirmFirstSync: () => {
      declined.current = false;
      void run(true);
    },
    declineFirstSync: () => {
      declined.current = true;
      setStatus({ state: 'idle', syncedAt: null, error: 'Sync is off on this browser until you merge.' });
    },
  }), [status, backup, run]);
}
