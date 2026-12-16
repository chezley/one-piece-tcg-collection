// Friends and head-to-head scores (ticket #191): friend codes and invite links, how friends are
// named, and the head-to-head score with a friend, from your games against them and theirs
// against you (a game both of you logged counts once).
// Ports: OnePieceTCG/OnePieceTCG/DeckBuilding/Friends.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Friends.kt. Change them together;
// friends.test.ts, FriendsTests.swift and FriendsTest.kt have the same cases.
// Server: web/worker/friends.ts (/api/friends/*); network side: web/src/state/friends.ts.

import { API_ORIGIN } from './account';
import type { LoggedGame } from './gameLog';
import type { MatchupSplit } from './matchups';

/** Friend codes: 8 characters without look-alikes (no 0/O, 1/I/L). Same as web/worker/friends.ts. */
export const CODE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
export const CODE_LENGTH = 8;
/** Longest name shown to friends (the server cuts longer ones). */
export const MAX_FRIEND_NAME = 30;

/** A friend. `name` null: they haven't chosen a name for Friends yet. */
export interface Friend {
  id: string;
  name: string | null;
  /** When you became friends (ISO). */
  since: string;
}

/** GET /api/friends */
export interface FriendsOverview {
  /** Your code, for friends to add you with. */
  code: string;
  /** Your name as friends see it. */
  name: string | null;
  friends: Friend[];
}

/** One of a friend's games against you, as they logged it: their Leader, their result. */
export interface FriendGame {
  id: string;
  date: string;
  leaderId: string;
  opponentId: string;
  won: boolean;
  wentFirst: boolean;
  loggedAt: string;
}

const CODE = new RegExp(`^[${CODE_ALPHABET}]{${CODE_LENGTH}}$`);

/**
 * The friend code in what the user typed, pasted or scanned (a friend QR code holds the invite
 * link): the code itself in any case, with spaces or dashes ("k7qm-2xpa"), or an invite link
 * (…/friend/K7QM2XPA, or the older …?friend=K7QM2XPA). Null when there's none.
 */
export function parseFriendCode(input: string): string | null {
  const text = input.trim();
  const fromLink = text.match(/(?:[?&]friend=|\/friend\/)([A-Za-z0-9-]+)/);
  const code = (fromLink ? fromLink[1] : text).toUpperCase().replace(/[\s-]/g, '');
  return CODE.test(code) ? code : null;
}

/** "K7QM-2XPA": easier to read out. */
export function formatFriendCode(code: string): string {
  return code.length === CODE_LENGTH ? `${code.slice(0, 4)}-${code.slice(4)}` : code;
}

/**
 * The invite link, also what a friend QR code holds (ticket #214). It opens the add-friend screen
 * in the app when installed (app links: web/worker/appLinks.ts), else My games on the website.
 */
export function inviteLink(code: string, origin: string = API_ORIGIN): string {
  return `${origin}/friend/${code}`;
}

/** How a friend is named in the apps. */
export function friendName(friend: Pick<Friend, 'name'> | null | undefined): string {
  return friend?.name?.trim() || 'Unnamed friend';
}

export const FRIEND_ERRORS: Record<string, string> = {
  not_found: 'No player has that friend code. Check it and try again.',
  self: 'That’s your own friend code.',
  already_friends: 'You’re already friends.',
  too_many_friends: 'You (or they) have reached the limit of 200 friends.',
  rate_limited: 'Too many attempts. Please wait a few minutes and try again.',
  unauthorized: 'You’ve been signed out. Please sign in again.',
  unavailable: 'Friends aren’t available right now. Please try again later.',
  not_a_friend_code: 'That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.',
};
export const FRIEND_ERROR_FALLBACK = 'That didn’t work. Please try again.';

export function friendErrorMessage(code: string): string {
  return FRIEND_ERRORS[code] ?? FRIEND_ERROR_FALLBACK;
}

/** Your logged games against this friend. */
export function gamesAgainst(games: readonly LoggedGame[], friendId: string): LoggedGame[] {
  return games.filter((g) => g.friendId === friendId);
}

/** Who logged a head-to-head game. */
export type H2HSource = 'both' | 'mine' | 'theirs';

/** A game between you and a friend, from your side: your Leader, your result. */
export interface H2HGame {
  date: string;
  leaderId: string;
  opponentId: string;
  won: boolean;
  wentFirst: boolean;
  /** When it was logged (yours when you both did): orders games of the same day. */
  loggedAt: string;
  source: H2HSource;
  /** You both logged it and both said you won (or both lost): it counts for neither. */
  disputed: boolean;
}

const cmp = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0);
const byLogged = <T extends { loggedAt: string; id: string }>(a: T, b: T) => cmp(a.loggedAt, b.loggedAt) || cmp(a.id, b.id);

/**
 * Puts your games against a friend and theirs against you together. Two logs are the same game
 * when they're on the same day with the same two Leaders the other way round; several such games
 * on one day pair up in the order they were logged. A game in both logs counts once (your copy);
 * a game only they logged is turned round to your side. Newest first.
 */
export function matchGames(mine: readonly LoggedGame[], theirs: readonly FriendGame[]): H2HGame[] {
  const key = (date: string, leaderId: string, opponentId: string) => `${date}|${leaderId}|${opponentId}`;
  const waiting = new Map<string, FriendGame[]>();
  for (const t of [...theirs].sort(byLogged)) {
    const k = key(t.date, t.opponentId, t.leaderId);
    const list = waiting.get(k);
    if (list) list.push(t);
    else waiting.set(k, [t]);
  }
  const out: H2HGame[] = [];
  for (const m of [...mine].sort(byLogged)) {
    const match = waiting.get(key(m.date, m.leaderId, m.opponentId))?.shift();
    out.push({
      date: m.date,
      leaderId: m.leaderId,
      opponentId: m.opponentId,
      won: m.won,
      wentFirst: m.wentFirst,
      loggedAt: m.loggedAt,
      source: match ? 'both' : 'mine',
      disputed: !!match && match.won === m.won,
    });
  }
  for (const list of waiting.values()) {
    for (const t of list) {
      out.push({
        date: t.date,
        leaderId: t.opponentId,
        opponentId: t.leaderId,
        won: !t.won,
        wentFirst: !t.wentFirst,
        loggedAt: t.loggedAt,
        source: 'theirs',
        disputed: false,
      });
    }
  }
  return out.sort((a, b) => cmp(b.date, a.date) || cmp(b.loggedAt, a.loggedAt) || cmp(a.leaderId, b.leaderId) || cmp(a.opponentId, b.opponentId));
}

export interface H2HMatchup {
  /** Your Leader. */
  leaderId: string;
  /** Your friend's Leader. */
  opponentId: string;
  record: MatchupSplit;
}

export interface HeadToHead {
  /** Your wins and games against the friend (disputed games left out). */
  overall: MatchupSplit;
  /** Games you both logged with the same result for both of you. */
  disputed: number;
  /** Per Leader matchup, most games first (then your Leader and theirs). */
  matchups: H2HMatchup[];
}

function split(games: number, wins: number): MatchupSplit {
  return { games, wins, winRate: games ? wins / games : null };
}

export function headToHead(games: readonly H2HGame[]): HeadToHead {
  const counted = games.filter((g) => !g.disputed);
  const groups = new Map<string, H2HGame[]>();
  for (const g of counted) {
    const k = `${g.leaderId}|${g.opponentId}`;
    const list = groups.get(k);
    if (list) list.push(g);
    else groups.set(k, [g]);
  }
  const wins = (gs: readonly H2HGame[]) => gs.filter((g) => g.won).length;
  const matchups = [...groups.values()]
    .map((gs) => ({ leaderId: gs[0].leaderId, opponentId: gs[0].opponentId, record: split(gs.length, wins(gs)) }))
    .sort((a, b) => b.record.games - a.record.games || cmp(a.leaderId, b.leaderId) || cmp(a.opponentId, b.opponentId));
  return {
    overall: split(counted.length, wins(counted)),
    disputed: games.length - counted.length,
    matchups,
  };
}

/** "3–1": your wins, then theirs. */
export function scoreLine(record: MatchupSplit): string {
  return `${record.wins}–${record.games - record.wins}`;
}
