-- Practice statistics (ticket #168): how players decided Keep or Mulligan with kinds of hands.
-- Applied by .github/workflows/deploy.yml like 0001.
--
-- Anonymous running totals only: no user ID, no device ID, no deck list, and no single rounds.
-- The bucket describes a kind of opening hand (web/src/lib/practice.ts → handBucket), e.g.
-- 'OP01-001:f:l2:c1:b0'.

CREATE TABLE practice_stats (
  bucket            TEXT PRIMARY KEY,
  kept              INTEGER NOT NULL DEFAULT 0,  -- rounds where the hand was kept
  mulliganed        INTEGER NOT NULL DEFAULT 0,  -- rounds where it was mulliganed
  kept_total        INTEGER NOT NULL DEFAULT 0,  -- sum of the round grades (0–100) of those rounds
  mulliganed_total  INTEGER NOT NULL DEFAULT 0,
  updated_at        INTEGER NOT NULL             -- unix ms
);
