-- Sync across devices (ticket #133). Applied by .github/workflows/deploy.yml like 0001.
--
-- Cost-aware: one row per document, not one per card. A user has one 'collection' document
-- (every owned printing), one 'settings' document and one 'deck:<id>' document per deck. Each
-- body is the JSON the backup file uses for that part (web/src/lib/backup.ts), so the shapes
-- match. A sync uploads only the documents that changed.
--
-- version goes up by one with every write; a write names the version it was based on and is
-- refused when another device wrote first (the client then merges and retries). A deleted deck
-- stays as a tombstone (deleted = 1, body NULL) so the other devices learn about it.

CREATE TABLE sync_docs (
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  doc_id      TEXT NOT NULL,               -- collection | settings | deck:<deck id>
  version     INTEGER NOT NULL,            -- 1, 2, 3… per document
  body        TEXT,                        -- JSON; NULL when deleted
  deleted     INTEGER NOT NULL DEFAULT 0,
  updated_at  INTEGER NOT NULL,            -- unix ms
  PRIMARY KEY (user_id, doc_id)
);
