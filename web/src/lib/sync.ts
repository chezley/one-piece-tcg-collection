// Sync across devices (ticket #133): what a device uploads, how it merges what another device
// changed, and what it shows before the first sync. Pure logic; the network and storage side is
// web/src/state/sync.ts. The server (web/worker/sync.ts) stores documents and refuses stale writes.
// Ports: OnePieceTCG/OnePieceTCG/Sync/Sync.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Sync.kt. Change them together;
// sync.test.ts, SyncTests.swift and SyncTest.kt have the same cases.
//
// Documents: 'collection' (every owned printing), 'settings' (marketplace and Quick buy's
// "only missing"), 'deck:<id>' per deck, 'game:<id>' per logged game (ticket #190) and 'binder' (the art picked for
// each binder pocket, ticket #186), in the backup file's shapes (backup.ts). Each device
// keeps, per document, the version and body it last synced (the base). Whatever differs from the
// base is waiting to upload, so changes made offline simply upload on the next sync.
//
// Conflicts (another device changed the same document since the base):
// - collection: merged per card (base + this device's change + the other device's change), so
//   no copies are lost when two devices edit at once; without a base (first sync) the larger
//   count of each card wins;
// - decks: last writer wins by `updatedAt`; an edit beats a deletion (no lost decks);
// - settings: this device wins (it wrote last); on the first sync the account's settings win;
// - games: never edited once logged, only added or deleted, so a deletion wins (tombstone);
// - binder art: merged per card (the pick this device changed since the base, else the other
//   device's); without a base (first sync) the account's pick wins for cards both have.
//
// Older apps don't know the 'binder' document: they leave it alone on the server (unreadable
// documents they don't hold are never uploaded), so it keeps working next to them.

import { parseCollection, parseDecks } from './backup';
import { parseBinderArt, type BinderArt } from './binder';
import { baseIdOf } from './printings';
import { gradingKey } from './grading';
import { normalizeGame, parseGames, sortGames, type LoggedGame } from './gameLog';
import type { Deck, OwnedCard } from './types';

export interface SyncSettings {
  marketplace: string;
  quickBuyOnlyMissing: boolean;
}

/** What syncs: the device's collection, decks, logged games, settings and binder art. */
export interface SyncData {
  collection: OwnedCard[];
  decks: Deck[];
  /** Newest first (gameLog.sortGames). */
  games: LoggedGame[];
  settings: SyncSettings;
  /** The art picked for each binder pocket: card ID -> printing ID (binder.ts). */
  binderArt: BinderArt;
}

export type DocBody = OwnedCard[] | Deck | LoggedGame | SyncSettings | BinderArt;

/** A document as the device last synced it. `body` null: a deleted deck or game. */
export interface BaseDoc {
  version: number;
  body: DocBody | null;
}

/** What a device remembers between syncs. `userId` is the account it last synced with. */
export interface SyncState {
  userId: string | null;
  docs: Record<string, BaseDoc>;
}

/** A document from the server (POST /api/sync/pull, or the current copy after a conflict). */
export interface RemoteDoc {
  id: string;
  version: number;
  body: unknown;
  deleted: boolean;
}

/** One write for POST /api/sync/push. */
export interface PushChange {
  id: string;
  baseVersion: number;
  body: DocBody | null;
  deleted: boolean;
}

export type PushResult = { id: string; ok: true; version: number } | { id: string; ok: false; current: RemoteDoc | null };

export const COLLECTION_ID = 'collection';
export const SETTINGS_ID = 'settings';
export const BINDER_ID = 'binder';
export const deckDocId = (deckId: string) => `deck:${deckId}`;
const DECK_PREFIX = 'deck:';
export const gameDocId = (gameId: string) => `game:${gameId}`;
const GAME_PREFIX = 'game:';
/** IDs the server accepts in a document ID (web/worker/sync.ts DOC_ID). A game with any other ID (only a hand-made backup has one) stays on the device. */
const SYNCABLE_ID = /^[A-Za-z0-9_-]{1,100}$/;
export const isSyncableGame = (game: LoggedGame) => SYNCABLE_ID.test(game.id);

export const emptySyncState = (): SyncState => ({ userId: null, docs: {} });

// ---- Normal forms ---------------------------------------------------------------------------
// Every platform writes the same data a little differently (key order, `art: {}` vs none,
// "…31Z" vs "…31.000Z"). Documents are compared and uploaded in one normal form so that such
// differences never count as changes.

/** An ISO date in JavaScript's toISOString form (milliseconds, Z); unparsable text as is. */
export function normalizeDate(value: string): string {
  const t = Date.parse(value);
  return Number.isNaN(t) ? value : new Date(t).toISOString();
}

const entryKey = (o: OwnedCard) => `${o.cardId}|${o.condition}|${o.printing ?? ''}${o.grading ? `|${gradingKey(o.grading)}` : ''}`;

/** One entry per card, condition, printing and grading (copies added up, earliest date), sorted, no empty ones. */
export function normalizeCollection(collection: OwnedCard[]): OwnedCard[] {
  const byKey = new Map<string, OwnedCard>();
  for (const o of collection) {
    if (o.quantity <= 0) continue;
    const key = entryKey(o);
    const date = normalizeDate(o.dateAdded);
    const seen = byKey.get(key);
    if (seen) {
      seen.quantity += o.quantity;
      if (date < seen.dateAdded) seen.dateAdded = date;
    } else {
      const entry: OwnedCard = { cardId: o.cardId, condition: o.condition, quantity: o.quantity, dateAdded: date };
      if (o.printing) entry.printing = o.printing;
      if (o.grading) entry.grading = o.grading;
      byKey.set(key, entry);
    }
  }
  return [...byKey.entries()].sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)).map(([, o]) => o);
}

const sortedRecord = <T>(r: Record<string, T> | undefined, keep: (v: T) => boolean) =>
  Object.fromEntries(Object.entries(r ?? {}).filter(([, v]) => keep(v)).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)));

/** The deck with sorted maps, no empty maps or zero counts, `format` only when casual, normal dates. */
export function normalizeDeck(deck: Deck): Deck {
  const out: Deck = {
    id: deck.id,
    name: deck.name,
    leaderId: deck.leaderId ?? null,
    cards: sortedRecord(deck.cards, (n) => n > 0),
    createdAt: normalizeDate(deck.createdAt),
    updatedAt: normalizeDate(deck.updatedAt),
  };
  const art = sortedRecord(deck.art, () => true);
  if (Object.keys(art).length) out.art = art;
  const artCopies = sortedRecord(deck.artCopies, (n) => n > 0);
  if (Object.keys(artCopies).length) out.artCopies = artCopies;
  if (deck.format === 'casual') out.format = 'casual';
  return out;
}

export const normalizeSettings = (s: SyncSettings): SyncSettings => ({ marketplace: s.marketplace, quickBuyOnlyMissing: s.quickBuyOnlyMissing });

/** Binder art with only real picks (an alternate printing of its card), sorted by card ID. */
export const normalizeBinderArt = (art: BinderArt): BinderArt => sortedRecord(parseBinderArt(art) ?? {}, () => true);

function canonical(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(canonical).join(',')}]`;
  if (value && typeof value === 'object') {
    const entries = Object.entries(value as Record<string, unknown>).filter(([, v]) => v !== undefined).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
    return `{${entries.map(([k, v]) => `${JSON.stringify(k)}:${canonical(v)}`).join(',')}}`;
  }
  return JSON.stringify(value);
}

/** Whether two documents (already in normal form, or null) are the same. */
export const sameBody = (a: DocBody | null | undefined, b: DocBody | null | undefined) => canonical(a ?? null) === canonical(b ?? null);

/** The device's data as documents, in normal form. */
export function toDocs(data: SyncData): Record<string, DocBody> {
  const docs: Record<string, DocBody> = {
    [COLLECTION_ID]: normalizeCollection(data.collection),
    [SETTINGS_ID]: normalizeSettings(data.settings),
    [BINDER_ID]: normalizeBinderArt(data.binderArt),
  };
  for (const deck of data.decks) docs[deckDocId(deck.id)] = normalizeDeck(deck);
  for (const game of data.games) if (isSyncableGame(game)) docs[gameDocId(game.id)] = normalizeGame(game);
  return docs;
}

/**
 * Reads a document from the server, which another (maybe newer or older) app wrote: the body in
 * normal form, null for a deleted deck or game, or undefined when it can't be read (then this device's
 * copy wins and replaces it).
 */
export function parseRemoteBody(id: string, body: unknown, deleted: boolean): DocBody | null | undefined {
  if (id.startsWith(DECK_PREFIX)) {
    if (deleted || body === null) return null;
    const deck = parseDecks([body])?.[0];
    return deck && deckDocId(deck.id) === id ? normalizeDeck(deck) : undefined;
  }
  if (id.startsWith(GAME_PREFIX)) {
    if (deleted || body === null) return null;
    const game = parseGames([body])?.[0];
    return game && gameDocId(game.id) === id ? game : undefined;
  }
  if (deleted) return undefined;
  if (id === COLLECTION_ID) {
    const collection = parseCollection(body);
    return collection ? normalizeCollection(collection) : undefined;
  }
  if (id === SETTINGS_ID) {
    const s = body as Partial<SyncSettings> | null;
    if (!s || typeof s !== 'object' || typeof s.marketplace !== 'string') return undefined;
    return { marketplace: s.marketplace, quickBuyOnlyMissing: s.quickBuyOnlyMissing === true };
  }
  if (id === BINDER_ID) {
    const art = parseBinderArt(body);
    return art ? normalizeBinderArt(art) : undefined;
  }
  return undefined;
}

// ---- Merging --------------------------------------------------------------------------------

/**
 * The collection after two devices changed it: per card, the base count plus both changes
 * (never below zero). Without a base (first sync), the larger count of each card.
 * The earliest date added wins.
 */
export function mergeCollection(base: OwnedCard[] | null, local: OwnedCard[], remote: OwnedCard[]): OwnedCard[] {
  const index = (list: OwnedCard[]) => new Map(normalizeCollection(list).map((o) => [entryKey(o), o]));
  const b = base ? index(base) : null;
  const l = index(local);
  const r = index(remote);
  const out: OwnedCard[] = [];
  for (const key of new Set([...l.keys(), ...r.keys()])) {
    const lo = l.get(key);
    const ro = r.get(key);
    const quantity = b
      ? Math.max(0, (lo?.quantity ?? 0) + (ro?.quantity ?? 0) - (b.get(key)?.quantity ?? 0))
      : Math.max(lo?.quantity ?? 0, ro?.quantity ?? 0);
    if (quantity <= 0) continue;
    const from = (lo ?? ro)!;
    const dates = [lo?.dateAdded, ro?.dateAdded].filter((d): d is string => !!d).sort();
    out.push({ ...from, quantity, dateAdded: dates[0] });
  }
  return normalizeCollection(out);
}

/** A deck both devices changed: the later `updatedAt` wins (the other device's on a tie); an edit beats a deletion. */
export function mergeDeck(local: Deck | null, remote: Deck | null): Deck | null {
  if (!local || !remote) return local ?? remote;
  return Date.parse(local.updatedAt) > Date.parse(remote.updatedAt) ? local : remote;
}

/** A game both devices changed: games are never edited, so only a deletion can differ, and it wins. */
export function mergeGame(local: LoggedGame | null, remote: LoggedGame | null): LoggedGame | null {
  return local && remote ? remote : null;
}

/** Settings both devices changed: this device's, except on the first sync (no base), where the account's win. */
export const mergeSettings = (hasBase: boolean, local: SyncSettings, remote: SyncSettings) => (hasBase ? local : remote);

/**
 * Binder art both devices changed, per card: the pick this device changed since the base (a
 * cleared pick included), else the other device's. Without a base (first sync), both devices'
 * picks are kept and the account's wins for a card both picked differently.
 */
export function mergeBinderArt(base: BinderArt | null, local: BinderArt, remote: BinderArt): BinderArt {
  const out: BinderArt = {};
  for (const cardId of new Set([...Object.keys(local), ...Object.keys(remote)])) {
    const mine = local[cardId];
    const theirs = remote[cardId];
    const pick = base ? (mine !== base[cardId] ? mine : theirs) : theirs ?? mine;
    if (pick) out[cardId] = pick;
  }
  return normalizeBinderArt(out);
}

function mergeBodies(id: string, base: BaseDoc | undefined, local: DocBody | null, remote: DocBody | null): DocBody | null {
  if (id === COLLECTION_ID) {
    return mergeCollection(base?.body ? (base.body as OwnedCard[]) : null, (local ?? []) as OwnedCard[], (remote ?? []) as OwnedCard[]);
  }
  if (id === SETTINGS_ID) return mergeSettings(!!base, local as SyncSettings, remote as SyncSettings);
  if (id === BINDER_ID) return mergeBinderArt(base?.body ? (base.body as BinderArt) : null, (local ?? {}) as BinderArt, (remote ?? {}) as BinderArt);
  if (id.startsWith(GAME_PREFIX)) return mergeGame(local as LoggedGame | null, remote as LoggedGame | null);
  return mergeDeck(local as Deck | null, remote as Deck | null);
}

/**
 * The apps store only cards in their own catalog, so a card added on a device with a newer
 * catalog would look deleted on one with an older catalog. This puts the base's cards that this
 * device doesn't know back into its documents, so they are kept rather than deleted.
 */
export function keepUnknownCards(localDocs: Record<string, DocBody>, baseDocs: Record<string, BaseDoc>, isKnownCard: (cardId: string) => boolean): Record<string, DocBody> {
  const out = { ...localDocs };
  const baseCollection = baseDocs[COLLECTION_ID]?.body as OwnedCard[] | null | undefined;
  const local = localDocs[COLLECTION_ID] as OwnedCard[] | undefined;
  if (baseCollection && local) {
    const unknown = baseCollection.filter((o) => !isKnownCard(o.cardId));
    if (unknown.length) out[COLLECTION_ID] = normalizeCollection([...local.filter((o) => isKnownCard(o.cardId)), ...unknown]);
  }
  for (const [id, doc] of Object.entries(localDocs)) {
    const base = baseDocs[id]?.body as Deck | null | undefined;
    if (!id.startsWith(DECK_PREFIX) || !base) continue;
    const deck = doc as Deck;
    const cards = { ...deck.cards };
    for (const [cardId, n] of Object.entries(base.cards)) if (!isKnownCard(cardId)) cards[cardId] = n;
    const leaderId = deck.leaderId ?? (base.leaderId && !isKnownCard(base.leaderId) ? base.leaderId : null);
    const art = { ...base.art, ...deck.art };
    for (const cardId of Object.keys(art)) if (isKnownCard(cardId) && !deck.art?.[cardId]) delete art[cardId];
    const artCopies = { ...base.artCopies, ...deck.artCopies };
    for (const printing of Object.keys(artCopies)) if (isKnownCard(baseIdOf(printing)) && !deck.artCopies?.[printing]) delete artCopies[printing];
    out[id] = normalizeDeck({ ...deck, cards, leaderId, art, artCopies });
  }
  return out;
}

// ---- One sync round -------------------------------------------------------------------------

export interface Reconciled {
  /** What the device should hold now. */
  data: SyncData;
  /** The new bases (documents taken from the server become the base). */
  docs: Record<string, BaseDoc>;
  /** What to upload. */
  pushes: PushChange[];
}

/**
 * Brings the device's data and the server's newer documents together. Documents only this device
 * changed are uploaded; documents only the server changed are taken; documents both changed are
 * merged, taken, and the merge uploaded.
 */
export function reconcile(local: SyncData, baseDocs: Record<string, BaseDoc>, remote: RemoteDoc[], isKnownCard?: (cardId: string) => boolean): Reconciled {
  const localDocs = isKnownCard ? keepUnknownCards(toDocs(local), baseDocs, isKnownCard) : toDocs(local);
  const docs: Record<string, BaseDoc> = { ...baseDocs };
  const remoteById = new Map(remote.filter((d) => d.version > (baseDocs[d.id]?.version ?? 0)).map((d) => [d.id, d]));
  const result: Record<string, DocBody | null> = {};
  const pushes: PushChange[] = [];
  const ids = [...new Set([...Object.keys(localDocs), ...Object.keys(baseDocs), ...remoteById.keys()])].sort();

  for (const id of ids) {
    const base = baseDocs[id];
    const mine = localDocs[id] ?? null;
    const changed = !sameBody(mine, base?.body ?? null);
    const theirs = remoteById.get(id);
    let body: DocBody | null = mine;
    let baseVersion = base?.version ?? 0;
    let upload = changed;
    if (theirs) {
      const remoteBody = parseRemoteBody(id, theirs.body, theirs.deleted);
      baseVersion = theirs.version;
      if (remoteBody === undefined) {
        // Unreadable: keep this device's copy and put it back on the server.
        upload = mine !== null || !!base;
        docs[id] = { version: theirs.version, body: base?.body ?? null };
      } else {
        docs[id] = { version: theirs.version, body: remoteBody };
        body = changed ? mergeBodies(id, base, mine, remoteBody) : remoteBody;
        upload = !sameBody(body, remoteBody);
      }
    }
    result[id] = body;
    if (upload && !(body === null && baseVersion === 0)) {
      pushes.push({ id, baseVersion, body, deleted: body === null });
    }
  }

  // Decks keep this device's order; new ones from the other devices go first, newest first.
  const localOrder = local.decks.map((d) => d.id);
  const deckIds = Object.keys(result).filter((id) => id.startsWith(DECK_PREFIX) && result[id]);
  const decks = deckIds.map((id) => result[id] as Deck);
  const known = decks.filter((d) => localOrder.includes(d.id)).sort((a, b) => localOrder.indexOf(a.id) - localOrder.indexOf(b.id));
  const added = decks.filter((d) => !localOrder.includes(d.id)).sort((a, b) => (a.createdAt < b.createdAt ? 1 : a.createdAt > b.createdAt ? -1 : 0));

  return {
    data: {
      collection: (result[COLLECTION_ID] as OwnedCard[] | null) ?? [],
      decks: [...added, ...known],
      games: sortGames([
        ...Object.keys(result).filter((id) => id.startsWith(GAME_PREFIX) && result[id]).map((id) => result[id] as LoggedGame),
        ...local.games.filter((g) => !isSyncableGame(g)),
      ]),
      settings: (result[SETTINGS_ID] as SyncSettings | null) ?? local.settings,
      binderArt: (result[BINDER_ID] as BinderArt | null) ?? local.binderArt,
    },
    docs,
    pushes,
  };
}

/**
 * Records what the server said about an upload: written documents become the base; for refused
 * ones, `conflicts` holds the server's copy to merge with in the next round. A document the
 * server no longer has loses its base, so the next round creates it again.
 */
export function applyPushResults(docs: Record<string, BaseDoc>, pushes: PushChange[], results: PushResult[]): { docs: Record<string, BaseDoc>; conflicts: RemoteDoc[]; retry: boolean } {
  const next = { ...docs };
  const conflicts: RemoteDoc[] = [];
  let retry = false;
  for (const r of results) {
    const push = pushes.find((p) => p.id === r.id);
    if (!push) continue;
    if (r.ok) {
      next[r.id] = { version: r.version, body: push.body };
    } else {
      retry = true;
      if (r.current) conflicts.push(r.current);
      else delete next[r.id];
    }
  }
  return { docs: next, conflicts, retry };
}

/** The `known` versions for POST /api/sync/pull. */
export const knownVersions = (docs: Record<string, BaseDoc>) => Object.fromEntries(Object.entries(docs).map(([id, d]) => [id, d.version]));

// ---- A whole sync -----------------------------------------------------------------------------

/** The server, as the sync loop sees it (web: state/sync.ts; tests: worker/api.ts directly). */
export interface SyncApi {
  pull(known: Record<string, number>): Promise<RemoteDoc[]>;
  push(changes: PushChange[]): Promise<PushResult[]>;
}

export interface SyncDevice {
  /** The device's data right now. */
  read(): SyncData;
  /** Replaces the device's data with what the sync brought. */
  write(data: SyncData): void;
  /** Saves what the device remembers between syncs (called after every step). */
  saveState(state: SyncState): void;
  /** Called once before a device's first sync with an account, while it still has its own data. */
  beforeFirstSync?(data: SyncData): void;
}

export type SyncOutcome = { kind: 'synced' } | { kind: 'confirm'; preview: FirstSyncPreview };

const MAX_ROUNDS = 4;

/**
 * One sync: pull what's new, merge, upload, and retry with the server's copy when another device
 * wrote first. A device that last synced with another account (or never) starts from scratch, and
 * when both it and the account have data it stops with a preview unless `confirmed`.
 * iOS: `SyncService.sync`; Android: `SyncManager.runSync`.
 */
export async function runSync(api: SyncApi, device: SyncDevice, saved: SyncState, userId: string, confirmed = false): Promise<SyncOutcome> {
  const first = saved.userId !== userId;
  let docs = first ? {} : saved.docs;
  let remote = await api.pull(knownVersions(docs));
  if (first) {
    const preview = firstSyncPreview(device.read(), remote);
    if (preview && !confirmed) return { kind: 'confirm', preview };
    if (hasData(device.read())) device.beforeFirstSync?.(device.read());
  }
  for (let round = 0; round < MAX_ROUNDS; round++) {
    const local = device.read();
    const r = reconcile(local, docs, remote);
    if (!sameData(r.data, local)) device.write(r.data);
    docs = r.docs;
    device.saveState({ userId, docs });
    if (r.pushes.length === 0) break;
    const after = applyPushResults(docs, r.pushes, await api.push(r.pushes));
    docs = after.docs;
    remote = after.conflicts;
    device.saveState({ userId, docs });
    if (!after.retry) break;
  }
  return { kind: 'synced' };
}

/** Whether two data sets hold the same documents. */
export function sameData(a: SyncData, b: SyncData): boolean {
  const da = toDocs(a);
  const db = toDocs(b);
  return [...new Set([...Object.keys(da), ...Object.keys(db)])].every((id) => sameBody(da[id], db[id]));
}

// ---- First sync -----------------------------------------------------------------------------

/** Whether there's anything to lose: any copies, deck or logged game. */
export const hasData = (data: Pick<SyncData, 'collection' | 'decks' | 'games'>) => data.collection.some((o) => o.quantity > 0) || data.decks.length > 0 || data.games.length > 0;

export interface DataSummary {
  cards: number;
  decks: number;
  games: number;
}

export function summarize(data: Pick<SyncData, 'collection' | 'decks' | 'games'>): DataSummary {
  return { cards: data.collection.reduce((n, o) => n + Math.max(0, o.quantity), 0), decks: data.decks.length, games: data.games.length };
}

export interface FirstSyncPreview {
  device: DataSummary;
  account: DataSummary;
  merged: DataSummary;
}

/** The data the account holds, from a full pull (deleted decks left out). */
export function remoteData(remote: RemoteDoc[], fallbackSettings: SyncSettings): SyncData {
  return reconcile({ collection: [], decks: [], games: [], settings: fallbackSettings, binderArt: {} }, {}, remote).data;
}

/**
 * What the first sync on this device will do, to show before it happens, or null when there's
 * nothing to ask (the device or the account has no data, so nothing can be lost).
 */
export function firstSyncPreview(local: SyncData, remote: RemoteDoc[]): FirstSyncPreview | null {
  const account = remoteData(remote, local.settings);
  if (!hasData(local) || !hasData(account)) return null;
  const merged = reconcile(local, {}, remote).data;
  return { device: summarize(local), account: summarize(account), merged: summarize(merged) };
}

/** "12 cards and 3 decks", or "12 cards, 3 decks and 5 logged games" when there are games. */
export function describeSummary(s: DataSummary): string {
  const plural = (n: number, word: string) => `${n.toLocaleString('en-US')} ${word}${n === 1 ? '' : 's'}`;
  if (s.games > 0) return `${plural(s.cards, 'card')}, ${plural(s.decks, 'deck')} and ${plural(s.games, 'logged game')}`;
  return `${plural(s.cards, 'card')} and ${plural(s.decks, 'deck')}`;
}

/** The explanation shown before the first sync of a device that has data, when the account has data too. */
export function firstSyncMessage(p: FirstSyncPreview, device = 'This device'): string {
  return `${device} has ${describeSummary(p.device)}; your account has ${describeSummary(p.account)}. `
    + `They will be merged into ${describeSummary(p.merged)}: nothing is deleted, and for cards in both the larger count is kept. `
    + 'A backup of this device’s data is saved first.';
}

/** "Synced just now", "Synced 5 min ago"… for the status line. */
export function lastSyncedText(syncedAt: number | null, now: number): string {
  if (syncedAt === null) return 'Not synced yet';
  const minutes = Math.floor((now - syncedAt) / 60_000);
  if (minutes < 1) return 'Synced just now';
  if (minutes < 60) return `Synced ${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `Synced ${hours} h ago`;
  return `Synced ${Math.floor(hours / 24)} d ago`;
}
