# CLAUDE.md

## Project

<!-- Describe your repo, stack, build/test commands here. Example: -->
<!-- Run tests with `npm test`. Lint with `npm run lint`. Build with `npm run build`. -->

## Android: back on, shipped to Google Play internal testing

Standing instruction from the repo owner (2026-12-09): **the Android pause
(2026-11-30) is lifted.** Android tickets may be claimed and worked again.

- The Android app ships to the Google Play **internal testing** track from
  the `testing` branch (`.github/workflows/play-internal.yml`, setup in
  `android/README.md` → Google Play). Keep `android/` building and its tests
  green: CI (`android.yml`) is part of "done" for any PR that touches it.
- Android is behind web and iOS (no accounts, live prices, tournaments…).
  Closing that gap is still done through its own tickets; from 2026-12-09 on,
  every **new** change also ships to Android in the same PR (next section).
- Google Play requires new apps and updates to target the latest API level
  (API 36 since 2026-08-31). Keep `targetSdk` current.

## Every change ships to web, iOS and Android

Standing instruction from the repo owner (2026-12-09, extends the earlier
web + iOS rule): **every change made to any of the apps must be made to all
three — the web app (`web/`), the iOS app (`OnePieceTCG/`) and the Android
app (`android/`) — in the same PR**: features, behavior changes, fixes and UI
changes. Do this without asking first.

- Port the logic as well as the UI. Shared logic lives in matching files, each
  naming the others in its header comment, e.g. `web/src/lib/quickBuy.ts` ↔
  `OnePieceTCG/OnePieceTCG/DeckBuilding/QuickBuy.swift` ↔
  `android/app/src/main/java/com/chezley/onepiecetcg/domain/QuickBuy.kt`.
- Mirror the web unit tests as XCTests and as Android JUnit tests
  (`android/app/src/test/…`) with the same cases, so all platforms provably
  behave the same.
- iOS: new Swift files must also be added to
  `OnePieceTCG/OnePieceTCG.xcodeproj/project.pbxproj` (the generated project
  is committed).
- CI builds and tests all three (`.github/workflows/web.yml`, `ios.yml`,
  `android.yml`). A change isn't done until all are green.
- If the change builds on something Android doesn't have yet (accounts, live
  prices, tournaments…), port what can be ported, then create a follow-up
  ticket (`pm create … --area frontend`) for the rest and name it in the PR.
- If something genuinely can't be ported, say so in the PR and the ticket
  rather than skipping it silently.

## Every app change bumps the version

Standing instruction from the repo owner (2026-12-01): **the version shown in
the app changes with every update.** Any PR that changes the app (`web/src`,
`web/public`, `web/index.html`, `OnePieceTCG/OnePieceTCG/` or `android/app/src/main/`, apart
from the card/play-rate/price data and tests) bumps the version by exactly one step.
Decide the level yourself, without asking:

- **patch** (1.0.0 → 1.0.1): bug fixes, small tweaks, wording, styling,
  performance. Nothing a user would call "new".
- **minor** (1.0.0 → 1.1.0): a new feature, screen, setting or option, or a
  behaviour change users will clearly notice.
- **major** (1.0.0 → 2.0.0): a big overhaul: a redesign of the whole app, a
  new main area (tab) of the app, or a change older versions can't handle
  (e.g. a backup format they can't import). Rare.

When a PR mixes several, take the highest. Always use the tool, never edit
versions by hand (it updates web, iOS and Android together):

```
python3 tools/version.py bump patch|minor|major
```

Bump from `develop`'s version (your PR's base, see below): after merging
`develop` into your branch, if `develop` moved on, re-run the bump from
`develop`'s version (`python3 tools/version.py
set X.Y.Z`). CI (`require-bump` in `web.yml`) fails a PR that changes the app
without exactly one step up from its base. State the bump and why in the PR
description and in `pm done`.

## Always tell the owner the version when you finish

Standing instruction from the repo owner (2026-12-04): **at the end of every
piece of work, tell the owner the app's version number** in your final
message, even when your work didn't change it. Give the version on your branch
(`python3 tools/version.py`) and say whether you bumped it (from what, to what,
and why). If you didn't touch the app, give `develop`'s current version.

## Develop, Testing, Staging, Production: PRs go to `develop`

Standing instruction from the repo owner (2026-12-15, replaces the 2026-12-01
"PRs go to `testing`" rule): **every change goes to Develop first.** The
website has four stages, one Cloudflare Worker each (`web/wrangler.jsonc`,
deployed by `.github/workflows/deploy.yml` on every push):

| branch    | stage      | URL                                            | who can open it |
|-----------|------------|------------------------------------------------|-----------------|
| `develop` | Develop    | https://optcg-develop.chezley-1997.workers.dev | owner only      |
| `testing` | Testing    | https://optcg-testing.chezley-1997.workers.dev | owner only      |
| `staging` | Staging    | https://optcg-staging.chezley-1997.workers.dev | owner only      |
| `main`    | Production | https://optcg.chezley-1997.workers.dev         | everyone        |

- Branch from `develop` and open every PR **into `develop`**, never into
  `testing`, `staging` or `main`. Wherever this file says to bump from or
  merge "`testing`" as your PR's base, read `develop`.
- Branches are **only promoted when the owner says so**: a PR `develop` →
  `testing`, `testing` → `staging`, `staging` → `main`, merged with
  **"Create a merge commit"** (never squash or rebase, or the branches drift
  apart). Never open or merge a promotion PR unless the owner asks you to.
- Google Play internal testing still ships from `testing`, so Android
  testers only get a change once the owner promotes it there.
- The data refreshes (`playrates.yml` every 6 hours, `spoilers.yml` every
  hour) commit to `main` and merge the data into `staging`, `testing` and
  `develop` themselves; data isn't an app change.

## You work tickets through `pm` (GitHub Issues)

This repo is worked by a fleet of parallel Claude Code agents. Tickets are
**GitHub Issues** driven by the `pm` CLI. GitHub is the single source of truth
for what is done, in progress, and open — never track work anywhere else, and
never edit issue labels/status by hand. Always go through `pm`.

Identify yourself: everything you do is attributed to `$PM_AGENT` (set it to a
unique name per agent). `$PM_REPO` selects the repo.

`pm` is the script `tools/pm` in this repo (Python 3 + an authenticated `gh`,
REST API only, so it works in Claude Code cloud sessions too). Put it on your
`PATH` from the repo root:

```
export PATH="$PWD/tools:$PATH" PM_AGENT=<unique-name>
```

### The loop you run

1. `pm list` — look at the board. Note what is already in progress and **who owns
   it**; never touch another agent's ticket.
2. `pm claim` — atomically take the highest-priority open ticket (or `pm claim N`
   for a specific one). If it says "No claimable tickets", you are done — stop.
3. `pm show <N>` — read the full ticket and its history before writing any code.
   **Then rename your session** right away (standing instruction from the
   owner): sessions start with a placeholder title like "Next PM claim", which
   is useless in the session list. Call the `set_session_title` tool
   (claude-code-remote) on your own session (`get_session` with no arguments
   gives its id) and title it `#<N> <ticket title>`, e.g.
   `#122 Deck builder: opening-hand simulator and draw odds (web + iOS + Android)`.
   If you claim a different ticket later in the same session, rename again.
   If `pm claim` finds nothing, rename it to say so (e.g. "PM: no claimable
   tickets").
4. Implement the requirements. Log meaningful progress and decisions as you go:
   `pm log <N> "what you did / decided / found"`. These notes are the memory the
   next agent relies on — log generously.
5. If you get stuck (missing info, broken dependency, needs a human):
   `pm block <N> "why"`, then go back to step 2. Don't sit on it.
6. When the requirements are fully implemented **and verified** (tests pass,
   build green): `pm done <N> "one-line summary of what shipped"`. This closes
   the issue.
7. Repeat from step 1.

### Hard rules

- One ticket at a time. Finish, `block`, or `release` before claiming another.
- Only `pm done` when it is genuinely done — never with failing tests, a partial
  implementation, or unresolved errors. If unsure, keep logging, or
  `pm release <N> "reason"` so another agent can take it.
- Respect ownership shown by `pm show`. Someone else's ticket is off-limits.
- **Parked tickets are the owner's.** A ticket whose title or block reason says
  PARKED (e.g. the paid tier) is on hold by the owner: never claim it, never
  `pm unblock` it, never work on it. Only the owner unparks it. `pm claim`
  refuses blocked tickets; only unblock a ticket another agent blocked when its
  notes say the thing it waited on has shipped (e.g. "unblock when #132 ships").
- Always `pm log` before you pause, block, or release, so no context is lost.
- Every ticket you create with `pm create` **must** pass
  `--area frontend|backend|both` — it is a required flag (the CLI rejects the
  command without it) so the board always shows whether a ticket is UI/client
  work, data/service work, or both. If a ticket's area changes later, fix it
  with `pm area N <frontend|backend|both>` rather than leaving it stale.

### Command cheat-sheet

```
pm list                     pm claim [N]           pm show N
pm next                     pm log N "message"     pm done N "summary"
pm block N "reason"         pm unblock N           pm release N ["reason"]
pm create "Title" --area frontend|backend|both      pm area N <area>
```
