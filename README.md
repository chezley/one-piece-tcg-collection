# LogPoseDeck (One Piece TCG Collection)

LogPoseDeck is an unofficial, fan-made app, not affiliated with Bandai. See `web/src/lib/legal.ts` for
the disclaimer, data sources and privacy policy.

An app for One Piece Card Game collectors, on iOS, Android and the web: track what you own, build
and validate decks, browse the full card catalog, and keep an eye on the
market value of your collection.

> **Status:** the website (`web/`), the iOS app (`OnePieceTCG/`) and the
> Android app (`android/`) have the same features: Browse, card detail with
> alternate arts, Decks (deck builder with play rates, alternate art per card
> and Quick buy to Cardmarket / TCGplayer), Collection, Stats and Settings
> (with a backup file that moves data between all three). Optional accounts
> (sign in with Apple, Google or Discord) are on the website and iOS; syncing
> data between devices is next.

## Platform

- **iOS** — Swift
- **Android** — Kotlin
- **Web** — React + TypeScript, responsive for phone and desktop (`web/`)

All three ship with the same features and are **always on the same version**.

### Versioning

The repo-root [`VERSION`](VERSION) file is the single source of truth for
every platform. Android (`versionName`/`versionCode`) and the website read it
at build time; the iOS project's `MARKETING_VERSION`/`CURRENT_PROJECT_VERSION`
are written by the version tool. Never change a version by hand:

```bash
python3 tools/version.py bump minor   # or: patch | major | set 1.2.0
python3 tools/version.py check        # CI runs this on every PR
```

Every pull request that changes the app (web or iOS) bumps the version by
exactly one step, and CI (`require-bump`) fails a PR that doesn't:

| Bump | Example | When |
|------|---------|------|
| patch | 1.0.0 → 1.0.1 | bug fixes, small tweaks, wording, styling, speed-ups |
| minor | 1.0.0 → 1.1.0 | new features or clearly visible behaviour changes |
| major | 1.0.0 → 2.0.0 | big overhauls: a redesign, a new main area of the app, or a change older versions can't handle (e.g. a backup they can't import) |

Card data, play rates, prices and test-only changes don't need a bump.

The build number is `major*10000 + minor*100 + patch` on both iOS and Android.
A feature counts as shipped only once it exists on all three platforms.

## Planned features

- **Collection tracking** — add and remove cards you own, with quantity
  and standard / alternate-art (parallel, reprint) printings tracked
  separately per card.
- **Deck building** — build decks and validate them against official
  deck-building rules (single leader, color restrictions, 50-card deck,
  card-copy limits).
- **Card database & search** — browse and search the full card catalog by
  set, color, card type, cost, power, and ability text.
- **Price tracking** — track market value of individual cards and your whole
  collection over time, sourced from a card-pricing provider.

## Tech stack

| Layer          | Choice                        |
|----------------|--------------------------------|
| iOS            | Swift, SwiftUI                |
| Android        | Kotlin, Jetpack Compose        |
| Web            | React, TypeScript, Vite (static site) |
| Card data      | TBD — evaluating card-database and pricing APIs |
| Backend        | Cloudflare Workers + D1: optional accounts (Apple, Google, Discord sign-in) in `web/worker/`; sync planned |

## Getting started

The iOS shell lives in `OnePieceTCG/` — see [`OnePieceTCG/README.md`](OnePieceTCG/README.md)
for build/run/test instructions. The Android shell lives in `android/` — see
[`android/README.md`](android/README.md) for build/run/test instructions.

The website lives in `web/` — see [`web/README.md`](web/README.md)
(`cd web && npm install && npm run dev`). It is published to Cloudflare in
four stages (see `CLAUDE.md` "Develop, Testing, Staging, Production"):

- **Develop** (private): https://optcg-develop.chezley-1997.workers.dev, from `develop`. Every PR lands here first.
- **Testing** (private): https://optcg-testing.chezley-1997.workers.dev, from `testing`.
- **Staging** (private): https://optcg-staging.chezley-1997.workers.dev, from `staging`.
- **Production** (public): **https://optcg.chezley-1997.workers.dev**, from `main`.

To promote, open a PR [develop → testing](https://github.com/chezley/one-piece-tcg-collection/compare/testing...develop?expand=1),
[testing → staging](https://github.com/chezley/one-piece-tcg-collection/compare/staging...testing?expand=1)
or [staging → main](https://github.com/chezley/one-piece-tcg-collection/compare/main...staging?expand=1)
and merge it with "Create a merge commit".

To try the UI on a physical phone without Xcode or Android Studio, there is an
Expo Go preview in `expo-preview/` — `cd expo-preview && npm install && npm start`,
then scan the QR code. See [`expo-preview/README.md`](expo-preview/README.md).
It is a testing surface only; the shipping apps remain native Swift and Kotlin.

## Roadmap

1. ~~Scaffold iOS project.~~ ~~Scaffold Android project.~~
2. Integrate a card-database source and seed the local card catalog.
3. Ship collection tracking (v1).
4. Add deck building + deck validation.
5. Add price tracking.
