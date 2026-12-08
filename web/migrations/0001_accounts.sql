-- Accounts (ticket #132). Applied with `wrangler d1 migrations apply DB --remote --env <stage>`
-- by .github/workflows/deploy.yml.
--
-- Every table that holds a user's data has user_id as the first column of its key or an index,
-- so a user's rows can later be moved to another D1 database (sharding by user ID; one D1 database
-- holds at most 10 GB). oauth_states and rate_limits are short-lived and hold no user data.
--
-- We store only: internal user ID, provider + provider user ID, email (if the provider gives one),
-- display name and dates. No passwords, no provider access or refresh tokens.

CREATE TABLE users (
  id           TEXT PRIMARY KEY,           -- random, URL-safe
  display_name TEXT,
  email        TEXT,
  created_at   INTEGER NOT NULL            -- unix ms
);

CREATE TABLE identities (
  user_id          TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  provider         TEXT NOT NULL,          -- apple | google | discord
  provider_user_id TEXT NOT NULL,          -- the provider's stable subject ID
  email            TEXT,
  email_verified   INTEGER NOT NULL DEFAULT 0,
  created_at       INTEGER NOT NULL,
  PRIMARY KEY (user_id, provider),
  UNIQUE (provider, provider_user_id)
);
CREATE INDEX identities_verified_email ON identities (email) WHERE email_verified = 1;

CREATE TABLE sessions (
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash  TEXT NOT NULL UNIQUE,        -- SHA-256 of the token, hex; the token itself is never stored
  platform    TEXT NOT NULL,               -- web | ios
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER NOT NULL,
  PRIMARY KEY (user_id, token_hash)
);
CREATE INDEX sessions_expiry ON sessions (expires_at);

-- One-time codes the iOS app swaps for a session token (after ASWebAuthenticationSession), and
-- short-lived tickets that let the app link another provider to the signed-in account.
CREATE TABLE login_codes (
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash   TEXT NOT NULL UNIQUE,
  kind        TEXT NOT NULL,               -- login | link
  challenge   TEXT,                        -- base64url SHA-256 of the app's verifier (login codes)
  expires_at  INTEGER NOT NULL,
  PRIMARY KEY (user_id, code_hash)
);

CREATE TABLE oauth_states (
  state         TEXT PRIMARY KEY,
  provider      TEXT NOT NULL,
  binder_hash   TEXT NOT NULL,             -- SHA-256 of the browser-binding cookie
  code_verifier TEXT,                      -- PKCE (Google, Discord)
  nonce         TEXT,                      -- OpenID nonce (Apple, Google)
  platform      TEXT NOT NULL,             -- web | ios
  challenge     TEXT,                      -- iOS: challenge for the one-time code
  link_user_id  TEXT,                      -- set when linking a provider to a signed-in account
  expires_at    INTEGER NOT NULL
);

CREATE TABLE rate_limits (
  key          TEXT PRIMARY KEY,           -- '<bucket>:<ip>:<window>'
  count        INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL
);
