-- Friends and head-to-head scores (ticket #191). Applied by .github/workflows/deploy.yml like 0001.
--
-- A player adds a friend by the friend's code (or invite link, which carries the code). Adding
-- makes both players friends of each other; either can remove the other again, which removes
-- both rows. Friends see each other's chosen name and, of the logged games, only the games
-- logged against them (web/worker/friends.ts reads those from sync_docs). Nothing else is shared.

-- One row per player who opened Friends: their code and the name their friends see.
CREATE TABLE friend_profiles (
  user_id     TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  code        TEXT NOT NULL UNIQUE,        -- 8 characters, e.g. 'K7QM2XPA'; can be replaced
  name        TEXT,                        -- shown to friends; NULL: not set yet
  created_at  INTEGER NOT NULL             -- unix ms
);

-- Stored both ways: (a, b) and (b, a).
CREATE TABLE friendships (
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  friend_id   TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (user_id, friend_id)
);
CREATE INDEX friendships_friend ON friendships (friend_id);
