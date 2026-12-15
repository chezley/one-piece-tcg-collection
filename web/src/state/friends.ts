// The website's side of Friends (ticket #191): talks to /api/friends/* (web/worker/friends.ts).
// The logic (codes, matching both players' logs, scores) is lib/friends.ts.
// iOS: OnePieceTCG/OnePieceTCG/Account/FriendsService.swift; Android: data/account/FriendsClient.kt.
//
// The friends list is kept in localStorage too, so My games can name friends while offline.
import { useCallback, useEffect, useState } from 'react';
import type { Friend, FriendGame, FriendsOverview } from '../lib/friends';
import { ACCOUNT_CHANGED, ApiError, accountApi, api } from './account';
import { load, save } from './storage';

export const FRIENDS_KEY = 'optcg.friends.v1';

const send = <T>(path: string, method: string, body?: unknown) =>
  api<T>(path, {
    method,
    ...(body === undefined ? {} : { body: JSON.stringify(body), headers: { 'Content-Type': 'application/json' } }),
  });

export const friendsApi = {
  overview: () => api<FriendsOverview>('/api/friends'),
  add: (code: string) => send<{ friend: Friend }>('/api/friends', 'POST', { code }),
  remove: (id: string) => send<{ ok: true }>(`/api/friends/${encodeURIComponent(id)}`, 'DELETE'),
  setName: (name: string | null) => send<{ name: string | null }>('/api/friends/name', 'PUT', { name }),
  newCode: () => send<{ code: string }>('/api/friends/code', 'POST'),
  games: async (id: string) => (await api<{ games: FriendGame[] }>(`/api/friends/${encodeURIComponent(id)}/games`)).games,
};

export type FriendsState =
  | { status: 'loading' }
  /** Accounts are off or nobody is signed in: Friends needs an account. */
  | { status: 'signedOut' }
  | { status: 'ready'; overview: FriendsOverview }
  | { status: 'error'; code: string };

/** The signed-in player's friend code, name and friends. */
export function useFriends() {
  const [state, setState] = useState<FriendsState>({ status: 'loading' });
  const [cached, setCached] = useState<Friend[]>(() => load<Friend[]>(FRIENDS_KEY, []));

  const reload = useCallback(async () => {
    let accounts = false;
    try {
      accounts = (await accountApi.config()).accounts;
    } catch {
      // No API here (or offline): same as signed out, but keep the cached list for names.
    }
    if (!accounts) {
      setState({ status: 'signedOut' });
      return;
    }
    try {
      const overview = await friendsApi.overview();
      setState({ status: 'ready', overview });
      setCached(overview.friends);
      save(FRIENDS_KEY, overview.friends);
    } catch (e) {
      if (e instanceof ApiError && (e.status === 401 || e.code === 'unavailable')) {
        setState({ status: 'signedOut' });
        setCached([]);
        save(FRIENDS_KEY, []);
      } else setState({ status: 'error', code: e instanceof ApiError ? e.code : 'offline' });
    }
  }, []);

  useEffect(() => {
    void reload();
    window.addEventListener(ACCOUNT_CHANGED, reload);
    return () => window.removeEventListener(ACCOUNT_CHANGED, reload);
  }, [reload]);

  /** The friends to show: the server's list, else the last one seen (offline). */
  const friends = state.status === 'ready' ? state.overview.friends : cached;
  return { state, friends, reload };
}
