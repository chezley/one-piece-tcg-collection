// Loads the user's saved collection and decks safely across app updates.
// The iOS app does the same for its SwiftData store in
// OnePieceTCG/OnePieceTCG/Persistence/Migration.swift: change them together.
//
// - The data's format version lives under `optcg.schemaVersion`. Data saved
//   before that key existed (`optcg.*.v1` alone) is version 1. The data keys
//   themselves never change, so an older version of the site still reads them.
// - Saved data runs through `migrate` (one step per version) and is then
//   validated with the backup checks (lib/backup.ts), so a wrong shape can't
//   crash the page.
// - Data that can't be parsed, migrated or validated is never thrown away:
//   the raw text is copied to `<key>.corrupt-<time>`, the app starts empty for
//   that key, and the problem is reported so the page can offer a download.

import { parseCollection, parseDecks } from '../lib/backup';
import { parseGames, type LoggedGame } from '../lib/gameLog';
import type { Deck, OwnedCard } from '../lib/types';

/** The format this version of the app reads and writes. Bump it with a new step in MIGRATIONS. */
export const SCHEMA_VERSION = 1;

export const SCHEMA_VERSION_KEY = 'optcg.schemaVersion';

/** The part of `localStorage` the loader uses (tests pass a fake). */
export interface KeyValueStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  readonly length: number;
  key(index: number): string | null;
}

export type UserDataKind = 'collection' | 'decks' | 'games';

/** What each kind of data loads as. Games (ticket #129) came after version 1 but need no step: older data simply has none. */
export interface UserDataTypes {
  collection: OwnedCard[];
  decks: Deck[];
  games: LoggedGame[];
}

/**
 * Migration steps: MIGRATIONS[n] turns version-n data into version n+1.
 * There are none yet. When the format changes, add the step here (and the
 * matching MigrationStage in Migration.swift), bump SCHEMA_VERSION, and keep
 * the version-1 fixtures in migrate.test.ts passing.
 */
const MIGRATIONS: Record<number, (kind: UserDataKind, data: unknown) => unknown> = {};

export class MigrationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'MigrationError';
  }
}

/** Brings parsed data of `version` up to SCHEMA_VERSION. Throws if it can't (e.g. data from a newer app). */
export function migrate(kind: UserDataKind, version: number, data: unknown): unknown {
  if (!Number.isSafeInteger(version) || version < 1) throw new MigrationError(`Unknown data version ${version}`);
  if (version > SCHEMA_VERSION) throw new MigrationError(`Data version ${version} is newer than this app (${SCHEMA_VERSION})`);
  let current = data;
  for (let v = version; v < SCHEMA_VERSION; v++) {
    const step = MIGRATIONS[v];
    if (!step) throw new MigrationError(`No migration from version ${v}`);
    current = step(kind, current);
  }
  return current;
}

/** The saved format version: 1 when the key is missing (data from before versioning). */
export function storedSchemaVersion(storage: KeyValueStorage): number {
  const raw = safeGet(storage, SCHEMA_VERSION_KEY);
  if (raw === null) return 1;
  const n = Number(raw);
  return Number.isSafeInteger(n) ? n : NaN;
}

/** Saved data that couldn't be read and was set aside. */
export interface RecoveredData {
  kind: UserDataKind;
  /** The key the data was saved under. */
  key: string;
  /** Where the original text was copied, or null if copying failed. */
  recoveryKey: string | null;
  /** The original text, exactly as it was stored. */
  raw: string;
}

export interface LoadResult<T> {
  value: T;
  /** False when the stored value must not be overwritten (it couldn't be read and copying it aside failed). */
  writable: boolean;
  recovered: RecoveredData | null;
}

const VALIDATORS: { [K in UserDataKind]: (v: unknown) => UserDataTypes[K] | null } = {
  collection: parseCollection,
  decks: parseDecks,
  games: parseGames,
};

/** Parses, migrates and validates the raw text stored for one kind of data. Null when it can't be read. */
export function readUserData<K extends UserDataKind>(kind: K, version: number, raw: string) {
  try {
    return VALIDATORS[kind](migrate(kind, version, JSON.parse(raw))) as UserDataTypes[K] | null;
  } catch {
    return null;
  }
}

export const recoveryKeyPrefix = (key: string) => `${key}.corrupt-`;

/**
 * Loads one kind of user data from `key`. Missing data loads as empty.
 * Unreadable data loads as empty too, after its text is copied to a
 * recovery key; the stored value itself is left alone.
 */
export function loadUserData<K extends UserDataKind>(
  storage: KeyValueStorage,
  kind: K,
  key: string,
  now: Date = new Date(),
): LoadResult<UserDataTypes[K]> {
  type T = UserDataTypes[K];
  const empty = [] as unknown as T;
  const raw = safeGet(storage, key);
  if (raw === null) return { value: empty, writable: true, recovered: null };
  const value = readUserData(kind, storedSchemaVersion(storage), raw);
  if (value) return { value: value as T, writable: true, recovered: null };
  const recoveryKey = keepAside(storage, key, raw, now);
  return { value: empty, writable: recoveryKey !== null, recovered: { kind, key, recoveryKey, raw } };
}

/**
 * Copies `raw` to `<key>.corrupt-<time>`, unless an earlier copy already
 * holds exactly this text (the same bad data seen on another visit).
 * Returns the recovery key, or null if it couldn't be written.
 */
function keepAside(storage: KeyValueStorage, key: string, raw: string, now: Date): string | null {
  const prefix = recoveryKeyPrefix(key);
  try {
    for (let i = 0; i < storage.length; i++) {
      const k = storage.key(i);
      if (k && k.startsWith(prefix) && storage.getItem(k) === raw) return k;
    }
    const recoveryKey = prefix + now.toISOString().replace(/[:.]/g, '-');
    storage.setItem(recoveryKey, raw);
    return storage.getItem(recoveryKey) === raw ? recoveryKey : null;
  } catch {
    return null;
  }
}

export const USER_DATA_KEYS: { [K in UserDataKind]: string } = {
  collection: 'optcg.collection.v1',
  decks: 'optcg.decks.v1',
  games: 'optcg.games.v1',
};

export interface UserData {
  collection: LoadResult<OwnedCard[]>;
  decks: LoadResult<Deck[]>;
  games: LoadResult<LoggedGame[]>;
}

/**
 * Loads the collection, decks and logged games at startup. When both read cleanly, data
 * migrated from an older format is written back and the format version is
 * recorded. When either couldn't be read, nothing is written except the
 * recovery copy, so the version keeps describing the data that is stored.
 */
export function loadAllUserData(storage: KeyValueStorage, now: Date = new Date()): UserData {
  const data: UserData = {
    collection: loadUserData(storage, 'collection', USER_DATA_KEYS.collection, now),
    decks: loadUserData(storage, 'decks', USER_DATA_KEYS.decks, now),
    games: loadUserData(storage, 'games', USER_DATA_KEYS.games, now),
  };
  if (data.collection.recovered || data.decks.recovered || data.games.recovered) return data;
  const version = storedSchemaVersion(storage);
  if (version === SCHEMA_VERSION && safeGet(storage, SCHEMA_VERSION_KEY) !== null) return data;
  try {
    if (version < SCHEMA_VERSION) {
      for (const kind of ['collection', 'decks', 'games'] as const) {
        if (safeGet(storage, USER_DATA_KEYS[kind]) !== null) storage.setItem(USER_DATA_KEYS[kind], JSON.stringify(data[kind].value));
      }
    }
    storage.setItem(SCHEMA_VERSION_KEY, String(SCHEMA_VERSION));
  } catch {
    // Storage unavailable: nothing was lost, the next visit tries again.
  }
  return data;
}

function safeGet(storage: KeyValueStorage, key: string): string | null {
  try {
    return storage.getItem(key);
  } catch {
    return null;
  }
}
