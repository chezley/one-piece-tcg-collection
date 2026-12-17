# One Piece TCG — website

The web version of the app, with the same features as the iOS and Android
apps: **Browse** the full catalog, **card detail** with owned copies per
printing (standard or alternate art) and condition, **Collection** (with a
standard / alternate-art filter), **Stats**, **Decks** (Leader picker, 50-card deck
builder with tournament / OPTCGSim play rates and deck-rule validation,
alternate-art choice per card and **Quick buy**) and **Settings**. One responsive layout serves both phone (bottom tab bar,
full-screen sheets) and desktop (sidebar, side-by-side card pool and deck).

React + TypeScript + Vite. Static output that can be hosted anywhere.

```bash
cd web
npm install
npm run dev      # http://localhost:5173
npm test         # deck rules, play-rate sorting, collection logic
npm run build    # -> web/dist
```

## Deployment

Hosted on Cloudflare Workers in four stages (`wrangler.jsonc`):
Develop (`develop` branch, private), Testing (`testing`, private), Staging (`staging`, private) and
Production (`main`, public) at **https://optcg.chezley-1997.workers.dev**.
`.github/workflows/deploy.yml` rebuilds and publishes a stage whenever its
branch changes `web/`, `VERSION`, the catalog, play rates or prices; you can
also run it by hand from the Actions tab. The deploy refuses to publish if
`tools/version.py check` fails, so the live site never drifts from the apps'
version. See the root `README.md` for promoting a release.

## Same data, same version as the apps

- `scripts/sync-data.mjs` (runs before `dev`/`build`) copies the catalog and
  play rates the native apps bundle (`OnePieceTCG/OnePieceTCG/CatalogData`,
  `PlayRates/playrates.json`) into `public/data/`. Don't edit `public/data`.
- The version shown in Settings comes from the repo-root `VERSION` file, the
  same file the iOS and Android builds use. See the root README.
- `src/lib/deckRules.ts`, `src/lib/playRates.ts`, `src/lib/matchups.ts` and
  `src/lib/tournaments.ts` are ports of the Swift `DeckRules` / `PlayRateStore` /
  `Matchups` / `Tournaments`. Change them together.
- **Tournaments** (`src/pages/TournamentsPage.tsx`) lists official Bandai events,
  store-run Regionals, community events and ChinoizeCups from `public/data/tournaments.json` (synced from
  `OnePieceTCG/OnePieceTCG/Tournaments/`, built by `tools/fetch_tournaments.py`);
  only events of the current format (the newest `OPnn` in the data, `currentFormat`)
  are shown, and a published decklist can be imported into Decks with one tap.
- **Spoilers** (`src/pages/SpoilersPage.tsx`, linked from the banner at the top
  of Browse) lists the next sets Bandai has announced, with a countdown; each
  set has a card list (Bandai's card list merged with the cards on its reveal
  site and unofficial Card Kaizoku / OPTCG.GG spoilers marked "via Card Kaizoku" / "via OPTCG.GG", list or grid) and links to
  Bandai's reveal site, card list and product page (and Card Kaizoku's and OPTCG.GG's spoilers), from `public/data/spoilers.json` (synced from
  `OnePieceTCG/OnePieceTCG/Spoilers/`, built by `tools/fetch_spoilers.py`).
  `src/lib/spoilers.ts` is the port of the Swift `Spoilers`; change them together.

## Alternate art and Quick buy

A card's page shows all its printings under **Alternate arts**; tapping one
shows it in the big image. In a deck, **Choose art** under a card (or next to the Leader) picks which
printing the deck uses: the standard art or one of the parallels / reprints
the catalog lists under `variants`. The choice is saved per deck in
`Deck.art` (base card ID → printing ID); deck rules still count copies by
base card ID.

A deck can also mix arts of one card, e.g. 4× OP17-040 Edward Newgate as
2× Standard, 1× TR, 1× SP. With more than one copy in the deck, the art picker
shows − / + under every art but the main one: + moves a copy from the main art
to that art, − moves it back. Tapping an art still plays every copy in it.
The extra arts are saved in `Deck.artCopies` (printing ID → copies); the main
art takes the rest, so it gains copies you add and loses copies you remove
first (`artSplit` in `src/lib/printings.ts`). The art button then reads
"2× Standard · 1× TR · 1× SP", and Quick buy asks for each art separately
(with "only cards I don't own", owned copies of the same art count first, then
any other art).

The collection tracks printings too: each owned entry is one card, condition
and printing (`OwnedCard.printing`, a printing ID such as `OP01-001_p1`, absent
for the standard art; `cardId` stays the base card ID, so totals, stats, deck
rules and Quick buy count every printing). On a card's page, the printing
chips in **In your collection** (or tapping an alternate-art tile) choose which
printing the condition steppers edit, and each tile shows how many copies of
it you own. **Collection** shows each entry's art and label ("Parallel 1 · Near
Mint"), sorts printings standard → parallels → reprints within a card, and
filters All / Standard / Alternate art (`src/lib/collection.ts`).

**⋯ → Quick buy** opens the marketplace chosen in **Settings → Quick buy**
straight away with the deck (optionally only the copies missing from your
collection) as a wants list, asking for the chosen art of every card. Neither site lets a static website write to a
user's account, so we use each site's own import (`src/lib/quickBuy.ts`):

- **Cardmarket**: copies an "Add deck list" list (`4x Roronoa Zoro OP01-025 (V.2)`)
  and opens Wants; the user creates a wants list and pastes it. V.1 is the
  standard art, V.N+1 is parallel `_pN`; reprints (`_rN`) are "any version".
- **TCGplayer**: opens Mass Entry pre-filled from the URL
  (`4 Roronoa Zoro (Parallel) [OP01]`, lines joined by `||`), where the user
  adds the matches to their cart or a saved list.

The marketplace (Cardmarket by default) and the "only cards I don't own yet"
option are saved in the browser.

Art tiles are named by rarity ("SP", "Manga Rare", "SR Alt Art") or, for a
reprint, by the product it was reprinted in ("PRB-01 Reprint", from
`Card.reprintSets`), with the printing's prices below, on the marketplace
picked in Settings (`src/lib/prices.ts`): TCGplayer shows the lowest listing
and the 7-day average in US dollars (from the OPTCG API, every printing);
Cardmarket shows the price and the 7-day average in euros (from Limitless TCG,
standard arts only; other arts show TCGplayer's, labelled). `tools/fetch_prices.py`
refreshes `data/prices.json` every 6 hours and keeps the week of history the averages need.

## Storage

The collection and decks are saved in the browser (`localStorage`).
Settings → Export / Import backup moves them between browsers and the iOS /
Android apps (same JSON, printings included; `src/lib/backup.ts`). Accounts
(below) don't sync data yet.

## Card art

Bandai's image server sends `Cross-Origin-Resource-Policy: same-site`, so
browsers won't show its card images on our site. Instead, the deploy
runs `tools/fetch_card_art.py`, which mirrors every card as a 360 px WebP
(~40 KB) into `art/` on our own site, plus `art/index.json` listing the cards
that have art. Cards missing from the index show a colored tile with cost,
name and power. CI caches the mirrored images, so a deploy only downloads new
cards.

Alternate arts are mirrored too (`art/OP01-001_p1.webp`), so the art picker
shows each printing; an alternate art that isn't mirrored falls back to the
standard art.

Local dev shows tiles by default. To see art locally (~210 MB, a few minutes,
needs `pip install pillow`):

```bash
npm run fetch-art   # writes public/art/ (gitignored)
```

## Scanner (Collection → Scan)

On a phone, `#/scan` (`src/pages/ScanPage.tsx`) opens the rear camera and reads the card number
(and a grading slab's label) with tesseract.js; the matching rules are `src/lib/cardScan.ts`,
shared with iOS and Android. The OCR worker, its WebAssembly cores and the English data (~11 MB,
only downloaded when the scanner opens) are copied from `node_modules` into `public/ocr/` by
`scripts/sync-data.mjs` (gitignored), so nothing loads from a CDN. Camera pictures never leave
the device. Two OCR workers run per frame: one reads the whole picture (number and slab label),
one just the enlarged number corner of the guide, which small numbers on real cards need.

Once a card number is read, `src/lib/artMatch.ts` (shared with iOS and Android) picks the art: the
card inside the on-screen guide is compared with each printing's art (`art/<printing>.webp`) as
an 8 × 11 grid of normalised colours. When one art is clearly closest it is added straight away;
otherwise (or when an art isn't mirrored) the confirm dialog opens with the best guess selected.
Continuous mode never asks and adds the closest art.

On a computer the page shows a QR code for `<this site>/scan`. The Worker (`worker/appLinks.ts`)
redirects `/scan` to `/#/scan`, and serves the files that let the phone open the app's scanner
instead of the browser:

### Scanner app links (owner setup)

The apps open two kinds of links from the site: `/scan` (the scanner hand-off QR code) and
`/friend/<CODE>` (friend invite links and friend QR codes, which open Add friend). Without the
files below they open in the browser instead: `/scan` → `/#/scan`, `/friend/<CODE>` →
`/#/games?friend=<CODE>`.

| File | Needs | Where it comes from |
|------|-------|--------------------|
| `/.well-known/apple-app-site-association` | `APPLE_TEAM_ID` | Apple Developer → Membership (already set if Sign in with Apple is configured); optional `APPLE_APP_ID` (default `com.chezley.onepiecetcg`) |
| `/.well-known/assetlinks.json` | `ANDROID_CERT_SHA256` | Play Console → Test and release → App integrity → App signing → *App signing key certificate* SHA-256 (`AB:CD:…`, several allowed, comma-separated) |

Set them as Worker secrets so deploys keep them (plain `vars` in the dashboard are replaced on
every `wrangler deploy`), e.g. for production:

```bash
npx wrangler secret put ANDROID_CERT_SHA256
```

Until a value is set its file is a 404 and the QR link simply opens the browser scanner. The
iOS App ID also needs the **Associated Domains** capability (`OnePieceTCG/README.md`). App links
only cover `logposedeck.com` and `www.`: the Develop/Testing/Staging hosts are behind Cloudflare
Access, so there the QR code always opens the browser scanner.

## Accounts (optional sign-in)

Signing in is optional: everything works signed out. Settings → Account signs in with **Apple,
Google or Discord** (no passwords, no email codes); `#/account` shows the linked sign-in methods
(add / remove, never the last one), **Export account data**, **Sign out** (this device or
everywhere) and **Delete account**. The iOS app has the same (Settings → Account), with native
Sign in with Apple.

### How it works

The stage Workers (`wrangler.jsonc`) run `worker/index.ts` for `/api/*` only; every other path is
the static site. Code: `worker/api.ts` (routes), `worker/db.ts` (D1), `worker/providers.ts`
([Arctic](https://arcticjs.dev) for OAuth 2.0 / OpenID Connect, [jose](https://github.com/panva/jose)
to check Apple's and Google's ID tokens against their published keys), schema in
`migrations/`. Client logic: `src/lib/account.ts` ↔ `OnePieceTCG/OnePieceTCG/Account/Account.swift`.

| route | what |
|---|---|
| `GET /api/auth/config` | `{accounts, providers, nativeApple}`; the apps hide sign-in when accounts are off |
| `GET /api/auth/{apple,google,discord}/start` | starts a sign-in (`?platform=ios&challenge=…` from the app, `?ticket=…` to link a method) |
| `GET/POST /api/auth/{provider}/callback` | the provider's redirect (Apple uses `form_post`) |
| `POST /api/auth/token` | iOS: swaps the one-time `code` + its `verifier` for a session token |
| `POST /api/auth/apple/native` | iOS: native Sign in with Apple identity token + nonce |
| `POST /api/auth/link-ticket` | a 10-minute ticket to add another method to the signed-in account |
| `POST /api/auth/refresh`, `POST /api/auth/signout[?all=1]` | rotate the token; sign out here / everywhere |
| `GET /api/account`, `GET /api/account/export`, `DELETE /api/account`, `DELETE /api/account/identities/{provider}` | profile, GDPR export, deletion, unlink |
| `POST /api/sync/pull`, `POST /api/sync/push` | sync across devices (below) |

- **Security**: OAuth `state` (single use, 10 minutes, stored in D1 and bound to the browser by a
  cookie), PKCE for Google and Discord, OpenID `nonce` for Apple and Google, ID-token signature,
  issuer, audience and expiry checks. The website's session is an `HttpOnly; Secure; SameSite=Lax`
  cookie, and cookie-authenticated changes must come from our own origin. The app's session is a
  bearer token in the Keychain; it gets it by swapping a 2-minute one-time code with a verifier
  only it knows, so a stolen `logposedeck://` redirect is useless.
- **Sessions**: 256-bit random tokens, stored only as SHA-256 hashes. 30 days, sliding (using one
  in its last 15 days extends it), `refresh` rotates it, sign-out revokes it.
- **Apple's client secret** is a JWT that expires; Arctic signs a fresh one from the `.p8` key for
  every token request, so nothing needs renewing every 6 months.
- **Account linking**: a new sign-in whose provider says its email is verified joins the account
  that already has that verified email. Linking while signed in uses a link ticket.
- **Rate limits**: 30 requests per IP per 10 minutes on `/api/auth/*`, 300 on the rest (D1 counters).
- **Data**: only internal user ID, provider + provider user ID, email, display name, dates and
  hashed sessions. Every user table is keyed by `user_id`, so users can later be spread over
  several D1 databases (10 GB each). Add new user tables to `deleteUser` and `exportUser` in
  `worker/db.ts`, and to the privacy policy (`src/lib/legal.ts` + `Legal.swift`).

Without a D1 database or provider keys, a stage serves `{"accounts": false}` and the apps show no
sign-in, so deploys never break.

### Sync across devices

Ticket #133. While signed in, the website and the iOS and Android apps sync the collection, decks and
marketplace settings (Settings → Account → Sync shows the status and a Sync now button). Server:
`worker/sync.ts`, table `sync_docs` (migration `0003_sync.sql`). Merge logic: `src/lib/sync.ts` ↔
`OnePieceTCG/OnePieceTCG/Sync/Sync.swift` ↔ `android/.../domain/Sync.kt` (same tests on all three);
the devices' side: `src/state/sync.ts`, `Sync/SyncService.swift`, `data/sync/SyncManager.kt`.

- **Cost-aware**: one row per document, not per card: `collection`, `settings` and `deck:<id>` per
  deck, each the JSON the backup file uses for it. A sync reads the user's rows once
  (`pull` returns only the documents newer than the versions the device sends) and writes only the
  documents that changed.
- **Versions**: each write names the version it was based on (`UPDATE … WHERE version = ?`); a stale
  one is refused and the server's copy comes back, so two devices can't both win. Deleted decks stay
  as tombstones so the other devices learn about them.
- **Offline first**: each device keeps the version and body it last synced of every document (the
  base). Whatever differs from the base uploads on the next sync, so offline changes need no queue.
- **Conflicts**: the collection merges per card (base + both devices' changes, so no copies are
  lost); decks are last-writer-wins by `updatedAt`, and an edit beats a deletion; settings keep the
  device's own. Cards an app's catalog doesn't have yet are kept, not deleted.
- **First sync** of a device with an account: when both have data, the device shows what will happen
  and asks first; they are merged (the larger count of each card, every deck), never overwritten, and
  a backup of the device's data is kept (website: `optcg.syncBackup.v1`, downloadable in Settings).
- Limits: 1.5 MB per document, 2,000 documents per account, 200 changes per push. Synced documents are
  part of the account export and deleted with the account.

### Friends and head-to-head scores

Ticket #191. Signed-in players add each other by friend code (8 characters, no look-alikes) or invite
link (`/#/games?friend=CODE`, which opens My games and offers to add them), then pick a friend as the
opponent when logging a game. Server: `worker/friends.ts`, tables `friend_profiles` and `friendships`
(migration `0004_friends.sql`). Logic: `src/lib/friends.ts` ↔ `DeckBuilding/Friends.swift` ↔
`domain/Friends.kt` (same tests); network: `src/state/friends.ts`, `Account/FriendsService.swift`,
`data/account/FriendsClient.kt`.

| Route | What it does |
|---|---|
| `GET /api/friends` | `{code, name, friends: [{id, name, since}]}` (makes the code on first use) |
| `POST /api/friends` | `{code}`: adds that player, both ways (`not_found`, `self`, `already_friends`, `too_many_friends`) |
| `PUT /api/friends/name` | `{name}`: the name friends see (max 30; `null` clears it) |
| `POST /api/friends/code` | a new code; the old one and its invite links stop working |
| `DELETE /api/friends/:id` | removes the friend, both ways |
| `GET /api/friends/:id/games` | the friend's synced games logged against you: `{games: [{id, date, leaderId, opponentId, won, wentFirst, loggedAt}]}` |

- A logged game carries `friendId` (the friend's account ID). The friend's games are read from their
  synced `game:<id>` documents, so they count once their device has synced. Notes, decks and other
  games are never shared; friends never see sign-in names or emails.
- Head-to-head (`matchGames`): two logs are the same game when they're on the same day with the two
  Leaders the other way round, paired in logging order; such a game counts once. If both players
  logged the same result it's *disputed* and left out of the score.
- Friends are part of the account export and removed with the account. 200 friends at most.

### Practice statistics (no sign-in)

`worker/practice.ts`, ticket #168: after a Practice round the apps send the *kind* of hand they
kept or mulliganed and the round's grade, and show how other players decided with hands like it.

| Route | What it does |
|---|---|
| `POST /api/practice/result` | `{bucket, choice: "keep"\|"mulligan", total: 0–100}`; returns the bucket's updated totals |
| `GET /api/practice/stats?bucket=…` | `{bucket, kept, mulliganed, keptTotal, mulliganedTotal}` |

A bucket is `Leader:f|s:l<0–4>:c<0–3>:b<0–2>` (`handBucket` in `src/lib/practice.ts`, also in
`Practice.swift` / `Practice.kt`). Only running totals are stored (`practice_stats`, migration
`0002_practice.sql`): no user, device or deck. It needs only the D1 database, not the OAuth keys, and
is limited to 30 requests per IP per 10 minutes. The apps show percentages from 20 rounds on.

### Owner setup checklist

Do this once per stage (Develop, Testing, Staging, Production). Develop, Testing and Staging sit behind Cloudflare
Access, so the iOS app always talks to Production (`https://logposedeck.com`); test the app flows
against Production, or temporarily change `Account.apiOrigin`.

1. **Cloudflare**: switch to the Workers Paid plan ($5/month). Create the databases:
   `npx wrangler d1 create optcg-develop`, `optcg-testing`, `optcg-staging`, `optcg`. In GitHub → Settings →
   Environments → `develop` / `testing` / `staging` / `production`, add the **variable** `D1_DATABASE_ID`
   with each database's ID. The next deploy binds it and applies `migrations/`.
   The `CLOUDFLARE_API_TOKEN` secret needs the **D1 Edit** permission as well as Workers.
2. **Google**: Google Cloud Console → APIs & Services → Credentials → OAuth client ID, type *Web
   application*. Authorized redirect URIs: `https://logposedeck.com/api/auth/google/callback`
   (and the `develop.` / `testing.` / `staging.` hosts). Consent screen scopes: `openid`, `email`, `profile`.
3. **Discord**: discord.com/developers → New Application → OAuth2. Redirect:
   `https://logposedeck.com/api/auth/discord/callback` (and the other stages). Scopes used:
   `identify email`.
4. **Apple** (developer.apple.com → Certificates, Identifiers & Profiles):
   - App ID `com.chezley.onepiecetcg`: enable **Sign in with Apple** (the app's entitlement is
     already in `OnePieceTCG.entitlements`).
   - A **Services ID** (e.g. `com.logposedeck.web`) with Sign in with Apple, primary App ID above,
     domains `logposedeck.com` (+ stages) and return URL
     `https://logposedeck.com/api/auth/apple/callback` (+ stages).
   - A **Key** with Sign in with Apple: download the `.p8` once, note its Key ID and your Team ID.
5. **OAuth keys in the Cloudflare Secrets Store** (shared by all three stages, dashboard only):
   - Cloudflare dashboard → **Secrets Store** (under *Account*/*Security*) → create the store if
     there is none, then **Create secret** for each key below. Name it exactly as listed, scope
     **Workers**, paste the value.

     | name | value |
     |---|---|
     | `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | from step 2 |
     | `DISCORD_CLIENT_ID`, `DISCORD_CLIENT_SECRET` | from step 3 |
     | `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_SERVICES_ID` | from step 4 |
     | `APPLE_PRIVATE_KEY` | the whole `.p8` file, `-----BEGIN…` and `-----END…` lines included |
     | `PSA_API_TOKEN` | PSA Public API access token, for the scanner's cert lookup (below) |

   - Copy the store's **ID** from the Secrets Store page. In GitHub → Settings → Secrets and
     variables → Actions → **Variables** (repository level, not an environment), add
     `SECRETS_STORE_ID` with that ID. Add it **after** all 9 secrets exist (a missing one fails the deploy). The next deploy of each
     stage binds them as `STORE_<NAME>` (`scripts/stage-config.mjs`, read in `worker/secrets.ts`).
   - The Cloudflare API token (`CLOUDFLARE_API_TOKEN`) needs **Secrets Store** read access (Edit if
     Read isn't offered) next to Workers and D1.
   - A key in the store wins over a per-Worker secret of the same name (Workers → *worker* →
     Settings → Variables and Secrets), which still works as a fallback or a per-stage override.
     Once the store works on a stage, its per-Worker copies of these 9 can be deleted.
   - Per-Worker only, optional: `APPLE_APP_ID` (the iOS bundle ID, default
     `com.chezley.onepiecetcg`). `AUTH_ORIGIN` (the address sign-ins return to) is already set
     for Production in `wrangler.jsonc` (`https://logposedeck.com`); Testing and Staging use the
     address they were opened on.

   A provider turns on once all of its keys are present. Never commit any of them.
6. **App Store Connect**: update the App Privacy answers (see `OnePieceTCG/README.md`) before
   submitting a build with accounts.

## Graded-card cert lookup (PSA)

When the scanner reads a PSA slab's label with a cert number, the website and the iOS and Android
apps ask `GET /api/cert/psa/<cert>` (`worker/cert.ts`), which calls PSA's Public API
(`https://api.psacard.com/publicapi/cert/GetByCertNumber/<cert>`) and returns the grade, year,
brand, card number, subject and variety. The scanner then fills in the grade and cert number,
picks the card from PSA's card number and narrows the art from the variety (`src/lib/certLookup.ts`,
ported to `CertLookup.swift` and `CertLookup.kt`). The native apps call https://logposedeck.com's
endpoint, so only the Worker holds the token.

- Token: `PSA_API_TOKEN`, from the Secrets Store (above) or a per-Worker secret
  (`npx wrangler secret put PSA_API_TOKEN --env <stage>`). Without it the endpoint answers
  503 `unavailable` and the scanner uses the label alone.
- PSA's free plan allows about 100 calls a day: answers are cached with the Cache API (found certs
  30 days, unknown ones a day) and each IP gets at most 20 uncached lookups per 10 minutes when the
  stage has a database.
- Only PSA has a public API. BGS, CGC, TAG and ARS slabs are read from the label (no scraping).

