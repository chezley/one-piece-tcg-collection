// Sync across devices (ticket #133): the server side of POST /api/sync/pull and /api/sync/push.
// Schema: web/migrations/0003_sync.sql. The clients' merge logic is web/src/lib/sync.ts ↔
// OnePieceTCG/OnePieceTCG/Sync/Sync.swift ↔ android/.../domain/Sync.kt; the server only stores
// documents and refuses a write based on an old version, it never merges.

import type { Db, Stmt } from './db';

/** collection | settings | binder | deck:<id> | game:<id>. Deck and game IDs are UUIDs (older browsers made shorter deck IDs). */
export const DOC_ID = /^(collection|settings|binder|(deck|game):[A-Za-z0-9_-]{1,100})$/;
/**
 * Documents newer than some apps (binder: ticket #186). An app that doesn't know one asks to
 * delete it when another device changes it; that change alone is refused like a stale write
 * (the app then keeps the server's copy), rather than the whole push.
 */
export const NEWER_DOCS: ReadonlySet<string> = new Set(['binder']);
/** Largest document body (JSON text). A 5,000-entry collection is about 500 KB; D1 rows hold 2 MB. */
export const MAX_BODY_BYTES = 1_500_000;
/** Most documents one account keeps (decks, logged games and their tombstones, plus collection and settings). */
export const MAX_DOCS = 10_000;
/** Most changes one push may carry. */
export const MAX_CHANGES = 200;

export interface SyncDoc {
  id: string;
  version: number;
  /** The document; null when it was deleted. */
  body: unknown;
  deleted: boolean;
  updatedAt: number;
}

interface Row { doc_id: string; version: number; body: string | null; deleted: number; updated_at: number }

export class SyncError extends Error {
  constructor(public code: 'bad_request' | 'too_large' | 'too_many_docs', public status = 400) {
    super(code);
  }
}

const toDoc = (r: Row): SyncDoc => ({
  id: r.doc_id,
  version: r.version,
  body: r.deleted || r.body === null ? null : JSON.parse(r.body),
  deleted: !!r.deleted,
  updatedAt: r.updated_at,
});

/**
 * The documents the device doesn't have yet: those whose version is above the one it knows
 * (`known`: doc ID → version), and all of them for a device that knows none.
 */
export async function pullDocs(db: Db, userId: string, known: unknown): Promise<{ docs: SyncDoc[] }> {
  const versions = known && typeof known === 'object' && !Array.isArray(known) ? known as Record<string, unknown> : {};
  const rows = (await db.prepare('SELECT doc_id, version, body, deleted, updated_at FROM sync_docs WHERE user_id = ?').bind(userId).all<Row>()).results;
  return {
    docs: rows
      .filter((r) => {
        const v = versions[r.doc_id];
        return !(typeof v === 'number' && v >= r.version);
      })
      .map(toDoc),
  };
}

export interface Change { id: string; baseVersion: number; body: unknown; deleted: boolean }

/** Checks a push request's body. Throws SyncError when anything is off. */
export function parseChanges(body: unknown): Change[] {
  const changes = body && typeof body === 'object' ? (body as { changes?: unknown }).changes : undefined;
  if (!Array.isArray(changes) || changes.length > MAX_CHANGES) throw new SyncError('bad_request');
  const seen = new Set<string>();
  return changes.map((c) => {
    if (!c || typeof c !== 'object') throw new SyncError('bad_request');
    const { id, baseVersion, body: docBody, deleted } = c as Record<string, unknown>;
    if (typeof id !== 'string' || !DOC_ID.test(id) || seen.has(id)) throw new SyncError('bad_request');
    if (!Number.isSafeInteger(baseVersion) || (baseVersion as number) < 0) throw new SyncError('bad_request');
    const isDeleted = deleted === true;
    // Only decks and games can be deleted; the collection, settings and binder always exist.
    if (isDeleted && !id.startsWith('deck:') && !id.startsWith('game:') && !NEWER_DOCS.has(id)) throw new SyncError('bad_request');
    if (!isDeleted && (docBody === undefined || docBody === null || typeof docBody !== 'object')) throw new SyncError('bad_request');
    seen.add(id);
    return { id, baseVersion: baseVersion as number, body: isDeleted ? null : docBody, deleted: isDeleted };
  });
}

/** A deletion of a document that always exists, from an app that doesn't know it (NEWER_DOCS). */
const refused = (c: Change) => c.deleted && NEWER_DOCS.has(c.id);

export type PushResult =
  | { id: string; ok: true; version: number }
  /** Another device wrote first: `current` is the server's copy, to merge with and push again. */
  | { id: string; ok: false; current: SyncDoc | null };

/**
 * Writes each change whose `baseVersion` is still the stored version (0: the document doesn't
 * exist yet). The check and the write are one statement, so two devices can't both win.
 */
export async function pushDocs(db: Db, userId: string, changes: Change[], now: number): Promise<{ results: PushResult[] }> {
  const texts = changes.map((c) => (c.deleted ? null : JSON.stringify(c.body)));
  if (texts.some((t) => t !== null && new TextEncoder().encode(t).length > MAX_BODY_BYTES)) throw new SyncError('too_large', 413);

  const creating = changes.filter((c) => c.baseVersion === 0 && !refused(c)).length;
  if (creating > 0) {
    const count = await db.prepare('SELECT COUNT(*) AS n FROM sync_docs WHERE user_id = ?').bind(userId).first<{ n: number }>();
    if ((count?.n ?? 0) + creating > MAX_DOCS) throw new SyncError('too_many_docs', 413);
  }

  const results: PushResult[] = [];
  for (const [i, c] of changes.entries()) {
    if (refused(c)) {
      const row = await db.prepare('SELECT doc_id, version, body, deleted, updated_at FROM sync_docs WHERE user_id = ? AND doc_id = ?')
        .bind(userId, c.id).first<Row>();
      results.push({ id: c.id, ok: false, current: row ? toDoc(row) : null });
      continue;
    }
    const text = texts[i];
    const stmt: Stmt = c.baseVersion === 0
      ? db.prepare('INSERT INTO sync_docs (user_id, doc_id, version, body, deleted, updated_at) VALUES (?, ?, 1, ?, ?, ?) ON CONFLICT (user_id, doc_id) DO NOTHING RETURNING version')
        .bind(userId, c.id, text, c.deleted ? 1 : 0, now)
      : db.prepare('UPDATE sync_docs SET version = version + 1, body = ?, deleted = ?, updated_at = ? WHERE user_id = ? AND doc_id = ? AND version = ? RETURNING version')
        .bind(text, c.deleted ? 1 : 0, now, userId, c.id, c.baseVersion);
    const written = await stmt.first<{ version: number }>();
    if (written) {
      results.push({ id: c.id, ok: true, version: written.version });
    } else {
      const row = await db.prepare('SELECT doc_id, version, body, deleted, updated_at FROM sync_docs WHERE user_id = ? AND doc_id = ?')
        .bind(userId, c.id).first<Row>();
      results.push({ id: c.id, ok: false, current: row ? toDoc(row) : null });
    }
  }
  return { results };
}

/** Synced documents for the account data export (GDPR), bodies included. */
export async function exportDocs(db: Db, userId: string) {
  const rows = (await db.prepare('SELECT doc_id, version, body, deleted, updated_at FROM sync_docs WHERE user_id = ? ORDER BY doc_id').bind(userId).all<Row>()).results;
  return rows.map((r) => ({ ...toDoc(r), updatedAt: new Date(r.updated_at).toISOString() }));
}
