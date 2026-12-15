// Backup file (Settings → Export / Import backup). The iOS and Android apps
// read and write the same JSON (OnePieceTCG/.../Persistence/Backup.swift,
// android/.../domain/Backup.kt): change them together.
//
// An imported file is untrusted: it is saved to localStorage and every page
// reads it, so a deck with the wrong shape (e.g. `"cards": null`) would break
// the site until the user deleted their data. Like the apps' typed decoders,
// parseBackup rejects the whole file when any entry has the wrong shape, and
// skips collection entries the apps skip (no copies, unknown condition).

import { parseBinderArt, type BinderArt } from './binder';
import { parseGames, type LoggedGame } from './gameLog';
import { APP_NAME } from './legal';
import { parseGrading } from './grading';
import { baseIdOf } from './printings';
import { CONDITIONS, type Condition, type Deck, type OwnedCard } from './types';

// Kept from before the app was renamed LogPoseDeck: older backups, and older app versions
// reading new ones, rely on it. Never change it.
export const BACKUP_APP_ID = 'one-piece-tcg';

export interface Backup {
  app: typeof BACKUP_APP_ID;
  version: string;
  exportedAt: string;
  collection: OwnedCard[];
  decks: Deck[];
  /**
   * The art picked for each card's binder pocket (lib/binder.ts). Optional:
   * left out when empty, and absent in backups from before the binder. Older
   * versions of the apps ignore it.
   */
  binderArt?: BinderArt;
  /**
   * Games logged in My games (lib/gameLog.ts). Optional: left out when empty, and absent in
   * backups from before the game log. Older versions of the apps ignore it.
   */
  games?: LoggedGame[];
}

export class NotABackupError extends Error {
  constructor() {
    super(`That file isn't a ${APP_NAME} backup.`);
    this.name = 'NotABackupError';
  }
}

type Json = Record<string, unknown>;

const isObject = (v: unknown): v is Json => typeof v === 'object' && v !== null && !Array.isArray(v);
const isString = (v: unknown): v is string => typeof v === 'string';
/** A whole number, as the apps' `Int` fields require (2.5 or "2" doesn't decode there). */
const isInt = (v: unknown): v is number => Number.isSafeInteger(v);

function isRecordOf<T>(v: unknown, isValue: (x: unknown) => x is T): v is Record<string, T> {
  return isObject(v) && Object.values(v).every(isValue);
}

function isOwnedEntry(
  v: unknown,
): v is Json & { cardId: string; condition: string; quantity: number; dateAdded: string; printing?: string | null; grading?: unknown } {
  return (
    isObject(v) &&
    isString(v.cardId) &&
    isString(v.condition) &&
    isInt(v.quantity) &&
    isString(v.dateAdded) &&
    (v.printing === undefined || v.printing === null || isString(v.printing)) &&
    parseGrading(v.grading) !== null
  );
}

/**
 * Copies only the known fields. `printing` is kept only when it is an
 * alternate printing of the entry's card (`OP01-001_p1` for `OP01-001`);
 * anything else means the standard art, as in the apps.
 */
function toOwned(o: { cardId: string; condition: string; quantity: number; dateAdded: string; printing?: string | null; grading?: unknown }): OwnedCard {
  const entry: OwnedCard = { cardId: o.cardId, condition: o.condition as Condition, quantity: o.quantity, dateAdded: o.dateAdded };
  if (o.printing && o.printing !== o.cardId && baseIdOf(o.printing) === o.cardId) entry.printing = o.printing;
  // A graded copy (slab). Older app versions ignore it and read the entry as a raw copy.
  const grading = parseGrading(o.grading);
  if (grading) entry.grading = grading;
  return entry;
}

function isDeck(v: unknown): v is Json {
  return (
    isObject(v) &&
    isString(v.id) &&
    isString(v.name) &&
    (v.leaderId === undefined || v.leaderId === null || isString(v.leaderId)) &&
    isRecordOf(v.cards, isInt) &&
    (v.art === undefined || v.art === null || isRecordOf(v.art, isString)) &&
    (v.artCopies === undefined || v.artCopies === null || isRecordOf(v.artCopies, isInt)) &&
    (v.format === undefined || v.format === null || isString(v.format)) &&
    isString(v.createdAt) &&
    isString(v.updatedAt)
  );
}

/** Copies only the known fields, so nothing unexpected reaches storage. */
function toDeck(v: Json): Deck {
  const deck: Deck = {
    id: v.id as string,
    name: v.name as string,
    leaderId: (v.leaderId as string | null | undefined) ?? null,
    cards: { ...(v.cards as Record<string, number>) },
    createdAt: v.createdAt as string,
    updatedAt: v.updatedAt as string,
  };
  if (isObject(v.art)) deck.art = { ...(v.art as Record<string, string>) };
  if (isObject(v.artCopies)) {
    const copies = Object.entries(v.artCopies as Record<string, number>).filter(([, n]) => n > 0);
    if (copies.length) deck.artCopies = Object.fromEntries(copies);
  }
  // Only 'casual' is stored; anything else (absent, 'tournament', unknown) is a tournament deck.
  if (v.format === 'casual') deck.format = 'casual';
  return deck;
}

/**
 * Validates a saved or imported collection: null if any entry has the wrong
 * shape; entries the apps skip (no copies, unknown condition) are dropped.
 * Also used for the collection saved in localStorage (state/migrate.ts).
 */
export function parseCollection(value: unknown): OwnedCard[] | null {
  if (!Array.isArray(value) || !value.every(isOwnedEntry)) return null;
  return value.filter((o) => o.quantity > 0 && (CONDITIONS as readonly string[]).includes(o.condition)).map(toOwned);
}

/** Validates saved or imported decks: null if any deck has the wrong shape. */
export function parseDecks(value: unknown): Deck[] | null {
  if (!Array.isArray(value) || !value.every(isDeck)) return null;
  return (value as Json[]).map(toDeck);
}

/** Parses and validates a backup file's text. Throws NotABackupError if it isn't one. */
export function parseBackup(text: string): Backup {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new NotABackupError();
  }
  if (!isObject(data) || data.app !== BACKUP_APP_ID || !isString(data.version) || !isString(data.exportedAt)) {
    throw new NotABackupError();
  }
  const collection = parseCollection(data.collection);
  const decks = parseDecks(data.decks);
  if (!collection || !decks) throw new NotABackupError();
  const backup: Backup = { app: BACKUP_APP_ID, version: data.version, exportedAt: data.exportedAt, collection, decks };
  if (data.binderArt !== undefined && data.binderArt !== null) {
    const binderArt = parseBinderArt(data.binderArt);
    // A wrong shape fails the whole file, as in the apps' typed decoders.
    if (!binderArt) throw new NotABackupError();
    if (Object.keys(binderArt).length) backup.binderArt = binderArt;
  }
  if (data.games !== undefined && data.games !== null) {
    const games = parseGames(data.games);
    if (!games) throw new NotABackupError();
    if (games.length) backup.games = games;
  }
  return backup;
}
