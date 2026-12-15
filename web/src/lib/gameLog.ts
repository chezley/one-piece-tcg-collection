// Personal matchup tracker (ticket #129): games the user logs by hand, their record per opposing
// Leader, and how it compares with the meta's matchup win rates (lib/matchups.ts).
// Ports: OnePieceTCG/OnePieceTCG/DeckBuilding/GameLog.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/GameLog.kt. Change them together;
// gameLog.test.ts, GameLogTests.swift and GameLogTest.kt have the same cases.
//
// Games are saved on the device (`optcg.games.v1`, iOS/Android: the `gameLog` preference) and
// travel in the backup file (`games`, optional: older app versions ignore it). There's no
// importer: OPTCGSim publishes no player data and Limitless has no per-player API (see #129).

import { DECK_FORMAT_NAMES, deckFormat } from './banList';
import { MAIN_DECK_SIZE, totalCards } from './deckRules';
import type { MatchupSplit } from './matchups';
import { LOW_SAMPLE_GAMES } from './matchups';
import type { Deck, PlayRateDataset } from './types';

/** Where a game was played. */
export type Venue = 'optcgsim' | 'locals' | 'regional' | 'other';

export const VENUES: readonly Venue[] = ['optcgsim', 'locals', 'regional', 'other'];

export const VENUE_NAMES: Record<Venue, string> = {
  optcgsim: 'OPTCGSim',
  locals: 'Locals',
  regional: 'Regional',
  other: 'Other',
};

export interface LoggedGame {
  id: string;
  /** Day the game was played, YYYY-MM-DD. */
  date: string;
  /** The user's Leader (kept even when the deck is deleted). */
  leaderId: string;
  /** The saved deck the user played, when there was one. */
  deckId?: string;
  /** The opponent's Leader. */
  opponentId: string;
  /** The opponent, when it was a friend (their account ID; ticket #191, lib/friends.ts). */
  friendId?: string;
  won: boolean;
  wentFirst: boolean;
  venue: Venue;
  note?: string;
  /** When it was logged (ISO): orders games of the same day. */
  loggedAt: string;
}

/** Longest note kept; longer ones are cut. */
export const MAX_NOTE_LENGTH = 500;
/** The user needs this many games against a Leader before it's compared with the meta… */
export const MIN_MY_GAMES = 3;
/** …the meta needs at least this many… */
export const MIN_META_GAMES = LOW_SAMPLE_GAMES;
/** …and the win rates must differ by at least this much to count as better or worse. */
export const VERDICT_MARGIN = 0.1;

const DATE = /^\d{4}-\d{2}-\d{2}$/;

type Json = Record<string, unknown>;
const isObject = (v: unknown): v is Json => typeof v === 'object' && v !== null && !Array.isArray(v);
const isString = (v: unknown): v is string => typeof v === 'string';
const optionalString = (v: unknown) => v === undefined || v === null || isString(v);

function isGame(v: unknown): v is Json {
  return (
    isObject(v) &&
    isString(v.id) && v.id.length > 0 &&
    isString(v.date) && DATE.test(v.date) &&
    isString(v.leaderId) && v.leaderId.length > 0 &&
    optionalString(v.deckId) &&
    isString(v.opponentId) && v.opponentId.length > 0 &&
    optionalString(v.friendId) &&
    typeof v.won === 'boolean' &&
    typeof v.wentFirst === 'boolean' &&
    isString(v.venue) &&
    optionalString(v.note) &&
    isString(v.loggedAt)
  );
}

/** Copies only the known fields: an unknown venue is 'other', an empty note, deck or friend is left out, a long note is cut. */
export function normalizeGame(g: LoggedGame): LoggedGame {
  const game: LoggedGame = {
    id: g.id,
    date: g.date,
    leaderId: g.leaderId,
    opponentId: g.opponentId,
    won: g.won,
    wentFirst: g.wentFirst,
    venue: (VENUES as readonly string[]).includes(g.venue) ? g.venue : 'other',
    loggedAt: g.loggedAt,
  };
  if (g.deckId) game.deckId = g.deckId;
  if (g.friendId) game.friendId = g.friendId;
  const note = (g.note ?? '').trim().slice(0, MAX_NOTE_LENGTH);
  if (note) game.note = note;
  return game;
}

/** Newest first: by date, then by when it was logged, then by ID. */
export function sortGames(games: readonly LoggedGame[]): LoggedGame[] {
  const cmp = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0);
  return [...games].sort((a, b) => cmp(b.date, a.date) || cmp(b.loggedAt, a.loggedAt) || cmp(a.id, b.id));
}

/**
 * Validates saved or imported games: null if any game has the wrong shape (a backup with one
 * then fails as a whole, as with the apps' typed decoders). Same IDs: the first one is kept.
 */
export function parseGames(value: unknown): LoggedGame[] | null {
  if (!Array.isArray(value) || !value.every(isGame)) return null;
  const seen = new Set<string>();
  const games: LoggedGame[] = [];
  for (const v of value as unknown as LoggedGame[]) {
    if (seen.has(v.id)) continue;
    seen.add(v.id);
    games.push(normalizeGame(v));
  }
  return sortGames(games);
}

export interface GameFilter {
  /** Only games played with this saved deck. */
  deckId?: string | null;
  /** First and last day (YYYY-MM-DD), both included. */
  from?: string | null;
  to?: string | null;
}

export function filterGames(games: readonly LoggedGame[], filter: GameFilter): LoggedGame[] {
  return games.filter(
    (g) =>
      (!filter.deckId || g.deckId === filter.deckId) &&
      (!filter.from || g.date >= filter.from) &&
      (!filter.to || g.date <= filter.to),
  );
}

export type DateRange = 'all' | '30d' | '90d' | 'set';

export const DATE_RANGES: readonly DateRange[] = ['all', '30d', '90d', 'set'];

export const DATE_RANGE_NAMES: Record<DateRange, string> = {
  all: 'All time',
  '30d': 'Last 30 days',
  '90d': 'Last 90 days',
  set: 'This set',
};

/** Adds `days` to a YYYY-MM-DD day. */
export function addDays(day: string, days: number): string {
  const t = Date.parse(`${day}T00:00:00Z`);
  return new Date(t + days * 86_400_000).toISOString().slice(0, 10);
}

/** First day of a range ending `today` (null: no limit). 'set' starts on the meta data's first day (`setStart`), else no limit. */
export function rangeStart(range: DateRange, today: string, setStart?: string | null): string | null {
  switch (range) {
    case '30d':
      return addDays(today, -29);
    case '90d':
      return addDays(today, -89);
    case 'set':
      return setStart && DATE.test(setStart) ? setStart : null;
    default:
      return null;
  }
}

function split(games: number, wins: number): MatchupSplit {
  return { games, wins, winRate: games ? wins / games : null };
}

export interface GameRecord {
  overall: MatchupSplit;
  first: MatchupSplit;
  second: MatchupSplit;
}

/** Wins and games, overall and by who went first. */
export function gameRecord(games: readonly LoggedGame[]): GameRecord {
  const firsts = games.filter((g) => g.wentFirst);
  const seconds = games.filter((g) => !g.wentFirst);
  const wins = (gs: readonly LoggedGame[]) => gs.filter((g) => g.won).length;
  return {
    overall: split(games.length, wins(games)),
    first: split(firsts.length, wins(firsts)),
    second: split(seconds.length, wins(seconds)),
  };
}

export type Verdict = 'better' | 'worse' | 'even';

/**
 * How the user's record compares with the meta's: null when either sample is too small
 * (under MIN_MY_GAMES or MIN_META_GAMES games), else better / worse by at least VERDICT_MARGIN, or even.
 */
export function verdict(mine: MatchupSplit, meta: MatchupSplit | null): Verdict | null {
  if (!meta || meta.winRate === null || mine.winRate === null) return null;
  if (mine.games < MIN_MY_GAMES || meta.games < MIN_META_GAMES) return null;
  const diff = mine.winRate - meta.winRate;
  // A little slack so 0.1 exactly (e.g. 0.6 vs 0.5) counts despite rounding.
  if (diff >= VERDICT_MARGIN - 1e-9) return 'better';
  if (diff <= -VERDICT_MARGIN + 1e-9) return 'worse';
  return 'even';
}

export interface MyMatchupRow extends GameRecord {
  leaderId: string;
  opponentId: string;
  /** The meta's record of `leaderId` against `opponentId` (null: no meta games). */
  meta: MatchupSplit | null;
  verdict: Verdict | null;
}

/**
 * The user's record per (own Leader, opposing Leader), most games first (then Leader and
 * opponent IDs), each next to the meta's record for the same matchup.
 */
export function myMatchups(games: readonly LoggedGame[], ds: PlayRateDataset): MyMatchupRow[] {
  const groups = new Map<string, LoggedGame[]>();
  for (const g of games) {
    const key = `${g.leaderId}|${g.opponentId}`;
    const list = groups.get(key);
    if (list) list.push(g);
    else groups.set(key, [g]);
  }
  const rows: MyMatchupRow[] = [];
  for (const list of groups.values()) {
    const { leaderId, opponentId } = list[0];
    const r = ds.matchups?.[leaderId]?.[opponentId];
    const meta = r && r.games > 0 ? split(r.games, r.wins) : null;
    const record = gameRecord(list);
    rows.push({ leaderId, opponentId, ...record, meta, verdict: verdict(record.overall, meta) });
  }
  const cmp = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0);
  return rows.sort((a, b) => b.overall.games - a.overall.games || cmp(a.leaderId, b.leaderId) || cmp(a.opponentId, b.opponentId));
}

/** The game logged last (by when it was logged): the form starts from its deck and venue. */
export function lastLogged(games: readonly LoggedGame[]): LoggedGame | null {
  let last: LoggedGame | null = null;
  for (const g of games) if (!last || g.loggedAt > last.loggedAt) last = g;
  return last;
}

/** Decks a game can be logged with: complete ones only (a Leader and a full 50-card main deck). */
export function loggableDecks<D extends Pick<Deck, 'leaderId' | 'cards'>>(decks: readonly D[]): D[] {
  return decks.filter((d) => !!d.leaderId && totalCards(d.cards) === MAIN_DECK_SIZE);
}

/** How a deck is offered in Log a game: its name and whether it's Competitive or Casual. */
export function deckChoiceLabel(deck: Pick<Deck, 'name' | 'format'>): string {
  return `${deck.name} (${DECK_FORMAT_NAMES[deckFormat(deck)]})`;
}
