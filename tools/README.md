# Data tools

Stdlib-only Python 3 scripts that build the data bundled into the apps.

## `fetch_catalog.py` — full card catalog

```bash
python3 tools/fetch_catalog.py --cache /tmp/opcg-html
```

Scrapes the official English card list (`en.onepiece-cardgame.com/cardlist`)
for every product in its series menu and writes one JSON file per card-ID
prefix to `OnePieceTCG/OnePieceTCG/CatalogData/`:

| Files | Contents |
|---|---|
| `OP01`–`OP18` | Booster packs (OP-14/OP-15 were released as `OP14-EB04` / `OP15-EB04`) |
| `EB01`–`EB05` | Extra boosters (`EB04` cards ship inside OP-14/OP-15) |
| `PRB01`, `PRB02` | Cards new in the Premium Boosters (their reprints keep their original ID) |
| `ST01`–`ST36` | Starter decks, Starter Deck EX and Ultra Decks |
| `P` | Promotion cards |

Cards are de-duplicated on their base card number: parallel / alt-art
printings (`_p1`, `_p2`, …) and reprints are folded into the original card and
listed in its `variants` / `products`. Each card has its category, colors,
cost or life, power, counter, attribute, traits, effect and trigger.

Each alt art's rarity goes in `variantRarities`, which the apps use to name
it: `SP` (Special Rare) and `TR` (Treasure Rare) as Bandai prints them; alt
arts handed out as promos by how they were distributed (where the card list
says they were obtained): `JDG` judge, `PRE` pre-release, `CS` championship /
regionals, `STP` store tournament (tournament & winner packs, Treasure Cups,
store events), and `UP` unnumbered promo for everything else (Premium Card
Collections, gift and anniversary sets, release events…). Manga rares (`MR`,
shown as "Manga Rare") aren't marked on Bandai's list, so they come from the
community [OPTCG API](https://optcgapi.com), whose names end "(Manga)"; this
covers manga reprints (`_rN`) too. Bandai's own SP / TR wins if the two
disagree. A plain booster or deck parallel keeps the card's rarity and shows
as e.g. "SR Alt Art".

`CatalogData/` is an Xcode folder reference, so a new set file is bundled
automatically, and `CatalogLoader` upserts it into existing installs on next launch.

## `fetch_playrates.py` — current-set play rates and matchups

```bash
python3 tools/fetch_playrates.py --cache /tmp/opcg-limitless
python3 tools/fetch_playrates.py --set OP18 --since 2026-11-16   # override the set detection
```

Runs **every 6 hours** in `.github/workflows/playrates.yml`, which commits the new
`playrates.json` to `main` and redeploys the website, but only when the stats
changed (`tools/data_changed.py` ignores the run time, window end and X search
cursor, which change every day); the iOS app downloads
the same file from the production website,
`https://logposedeck.com/data/playrates.json` (and `/data/prices.json`,
`/data/price-history.json`), and
uses it from its next launch.

Pulls One Piece tournaments from the public [Limitless TCG API](https://docs.limitlesstcg.com/developer.html)
(no key, ≤ 50 requests / 5 min; the script spaces requests ~6.5 s apart;
`--cache` keeps responses of events older than 3 days, which no longer change).
Every Limitless event records its platform: events played on **OPTCGSim**
(`platform: SIM`) count as OPTCGSim data, all others as tournament data.

**Current set only.** Limitless has no set field, but organisers tag event
names with it (`[OP18] ChinoizeCup`, `Dressrosa Tournament-OP17.5`). The
current set is the newest `OPxx` tag found on at least two events, and the
window starts on the day of its first tagged event. Events after that day
tagged only with an older OP set are dropped.

For each Leader, a card's **play rate** = share of that Leader's decklists
that run ≥ 1 copy. We also store the average copies when played and the rate split by source.

Events that publish only each player's Leader and record, not the list (most
ChinoizeCups), are still used: they count towards each Leader's appearances
(`entries`, split into `tournamentEntries` / `simEntries` / `xEntries`) and its
`wins` / `losses` / `ties`. The apps order the Leader picker by appearances.
They never count towards card play rates, which use full decklists only
(`decks` / `cards`). Output: `OnePieceTCG/OnePieceTCG/PlayRates/playrates.json`.

**Matchups** (`matchups`: Leader → opponent → `games` / `wins`) come from each
event's pairings, game by game, with both players' Leaders from the standings;
mirrors, byes and ties are skipped. Only Leaders with ≥ 1% of appearances get
rows. The apps' Matchups screen (Decks → Matchups) ranks the 20 Leaders with
the best win rate adjusted for sample size (`web/src/lib/matchups.ts` ↔
`DeckBuilding/Matchups.swift`).

Limits of the data:
- OPTCGSim itself publishes no match, deck or ladder statistics, so only
  OPTCGSim *tournaments* hosted on Limitless are covered, not casual or ranked SIM games.
- **Nobody publishes who went first.** Limitless pairings record only the
  winner. The dataset and apps support `firstGames` / `firstWins` /
  `secondGames` / `secondWins` per matchup; the apps show "–" until a source fills them.
- Some events (e.g. most ChinoizeCups) publish only each player's Leader, not
  the list; those inform Leader popularity, win rate and matchups but not card play rates.
- Events with non-standard rules (`EXTRA`, `CUSTOM` formats) and events with fewer
  than `--min-players` (default 8) players are excluded.
- Early in a set the samples are small; the apps show games played and fade
  matchups with fewer than 10 games.

## `fetch_x_decklists.py` — decklists and results posted on X

```bash
X_BEARER_TOKEN=... python3 tools/fetch_x_decklists.py
python3 -m doctest tools/fetch_x_decklists.py   # parser tests
```

Searches recent posts (last 7 days) through the official X API v2 and keeps
those that list a deck in text form (`1xOP18-001`, `4x OP18-005`,
`OP18-005 x4`) or name a Leader card with a record (`went 5-1`). Results
accumulate in `tools/data/x_posts.json`; `fetch_playrates.py` merges the
current set's posts as source `x` (50-card lists feed card play rates; records
feed Leader win rates). X posts have no opponent, so they don't feed matchups,
and decklists posted only as images are skipped.

Needs an X API plan with recent search (paid). Add the app's bearer token as
the repository secret `X_BEARER_TOKEN`; without it the daily job skips X.

Play rates refresh themselves; still re-run `fetch_catalog.py` after each set
release so new Leaders and cards have names and art in the apps.

## `fetch_spoilers.py` — upcoming sets for Spoilers

```bash
python3 tools/fetch_spoilers.py --cache /tmp/opcg-spoilers
python3 -m doctest tools/fetch_spoilers.py   # parser tests
```

Runs **every hour** in `spoilers.yml` (commits only when the cards change) and writes
`OnePieceTCG/OnePieceTCG/Spoilers/spoilers.json` for the apps' Spoilers
screen (the banner at the top of Browse). From Bandai's official English site:

- **Upcoming sets**: every booster / extra / premium booster and starter /
  ultra deck on `en.onepiece-cardgame.com/products/` whose release date is
  today or later, with its pre-release date, MSRP, contents, blurb, feature
  highlights and product / feature images (the feature art usually shows
  the new Leaders). A set drops off the day after its release; run
  `fetch_catalog.py` then so its cards join the catalog.
- **Revealed cards**: as soon as the English card list, or the Asia-English
  one (`asia-en.onepiece-cardgame.com`, same layout), carries an upcoming set,
  its cards that aren't in the catalog yet are included with full text.
  `cardListURL` links that card list.
- **Bandai's reveal site**: for some sets Bandai opens a special page
  (e.g. `en.onepiece-cardgame.com/products/boosters/op17/`) showing off
  featured cards. When an upcoming set has one (linked from its product page,
  or at `/products/boosters|decks/<id>/`), it's linked as `revealURL` and its
  featured cards (number, name, caption, art) go in `reveals`. The apps merge
  both into each set's **card list** (list or grid) and link Bandai's reveal
  site, card list and product page.
- **Community spoilers (unofficial)**: Bandai's English sites only list cards
  near release, so cards already spoiled elsewhere (mostly Bandai Japan's
  reveals) come from Card Kaizoku (`cdn.cardkaizoku.com/card_data.json`, the
  file its `/spoilers` pages read) and OPTCG.GG (`www.optcg.gg/search`, its
  `/spoilers` page). Card Kaizoku comes first; OPTCG.GG fills in what a Card
  Kaizoku card leaves blank and adds the cards it doesn't have. Card Kaizoku
  cards get `source: "cardkaizoku.com"` (link: the card on Card Kaizoku) and
  the set gets `kaizokuURL`.
  Cards of an upcoming set that neither Bandai's card list nor the catalog
  has are added with `source: "optcg.gg"` and `sourceURL` (the card's OPTCG.GG
  page); the set gets `communityURL`. The apps mark them "via OPTCG.GG" and
  link the source. Unknown stats (OPTCG.GG uses 0) become null.

Until Bandai opens a reveal site or lists the set, it shows its announcement only.
`tools/fetch_card_art.py` mirrors the product art (`spoiler-*.webp`), the
card-list and OPTCG.GG cards' art and the reveal-site art (`reveal-*.webp`) for the website.

## `fetch_tournaments.py` — tournament results and decklists

```bash
python3 tools/fetch_tournaments.py --cache /tmp/opcg-tournaments
python3 -m doctest tools/fetch_tournaments.py   # parser tests
```

Builds `OnePieceTCG/OnePieceTCG/Tournaments/tournaments.json`, which the apps'
**Tournaments** tab shows (and from which a decklist can be imported into Decks;
`web/src/lib/tournaments.ts` ↔ `Tournaments/Tournaments.swift`). Runs every 6 hours in
`playrates.yml`; the iOS app downloads the same file from the website.

- **Official Bandai events** (World Finals, Championship Finals, Regionals,
  Treasure Cups, ChinoizeCup season qualifiers) of the last 12 months come from
  [onepiece.limitlesstcg.com](https://onepiece.limitlesstcg.com/tournaments),
  which publishes each event's top 16 with full decklists. It has no API, so the
  HTML is parsed (requests ~1.5 s apart). Decklist pages never change and are
  always cached; event pages are cached once 3 days old.
- **ChinoizeCups** (and other online events with ≥ 128 players) of the last 120
  days come from the play.limitlesstcg.com API. Most ChinoizeCups publish only
  each player's Leader and record, so those placings show without a list.
- **Store-run Regionals and community events** (Victory Road's Alicante
  Regionals, X3 Invitational, iKailaCup, ...) of the last 12 months come from
  [OPTCG.GG](https://www.optcg.gg/deck-lists/tournaments), whose robots.txt
  allows every path. The event list and event pages are HTML; each decklist is
  read from `/api/deck-lists/<id>`, the JSON its decklist page loads (requests
  ~1.5 s apart, lists always cached). ChinoizeCups (Limitless has them), Egman
  Events' own cups and any event Limitless already lists (same day ±1, same
  city) are skipped. Events that aren't one of Bandai's tiers get the kind
  `community` (the apps' "Community" chip, with Limitless's online events).
  OPTCG.GG publishes no player counts or countries. If the site is down, the
  Limitless events still ship. OPTCG.GG's event list only shows its latest ~50
  events, so every event seen is remembered in `data/gg_events_seen.json`
  (slug, name, day; committed by the refresh) and its page re-read on later
  runs until it is older than the 12-month window.
- **Japanese official events** (Championship area events and area finals, the
  Mera Mera Fruit Battle) of the last 12 months come from Bandai's results
  site [Bandai TCG+D](https://d.bandai-tcg-plus.com/opja/tournament), which
  shows each event's top 8 with full decklists (robots.txt restricts no path).
  The list and event pages embed their data as JSON. Only single-player
  Standard events are kept (no Extra or team events); names are put into
  English ("Championship 26-27 Season 2 Area Event – Osaka"), the country is
  `JP`, and the format is the newest booster set the lists play (carried
  forward, so a small top cut can't show an older set). No player counts. Japan's card pool runs
  ahead of the English one, so some cards may not be in the catalog yet; deck
  import skips those. There's no public source for China: its results are
  only in Bandai China's app, behind a login.

Each event keeps its top `--top` (default 16) placings: place, player, Leader,
record (when published) and main deck (when published). The first run takes
about 20 minutes; later runs with the cache need only a few requests.

## `build_demo.py` — web demo of the deck builder

```bash
python3 tools/build_demo.py
```

Builds `demo/deck-builder-demo.html`, a single-file web mock-up of the iOS
Decks tab (Leader picker, color-filtered pool sorted by play rate, 50-card
deck rules) from the bundled catalog and play-rate data, for previewing the
deck builder without Xcode. It is a mock-up, not the SwiftUI app. Card art is
embedded only for the IDs passed with `--art` (default: the top 3 Rocks.D.Xebec
cards) to keep the file small; other cards show a colored tile. Re-run it after
refreshing the catalog or play rates.

## `fetch_card_art.py` — card art for the website

```bash
python3 tools/fetch_card_art.py --out web/public/art   # or: cd web && npm run fetch-art
```

Bandai's image server sends `Cross-Origin-Resource-Policy: same-site`, so
browsers won't show its images on other sites. This mirrors every card in
`CatalogData/` as a 360 px WebP (~40 KB, ~130 MB total) plus an `index.json`
of the IDs that have art, which the website serves from its own host. Existing
files are skipped, so re-runs only fetch new cards. The website deploy
(`deploy.yml`) runs it automatically (with a cache), and fails rather than publishing if more
than 5% of cards have no art. Needs Pillow. The native apps load art directly
from Bandai and don't need this.

## `pm` — the agent ticket CLI (GitHub Issues)

```bash
export PATH="$PWD/tools:$PATH" PM_AGENT=my-agent
pm list
```

Not a data tool: the ticket board agents work through (see `CLAUDE.md` for
the workflow). Tickets are GitHub Issues; status, priority and area are
`pm:*` / `area:*` labels, and claims, ownership and notes are structured
`pm-claim` / `pm-owner` / `pm-note` comments. Run `pm --help` for commands.

It calls GitHub only through the REST API (`gh api`), never GraphQL or the
`gh issue` / `gh label` porcelain, so it works in Claude Code cloud sessions,
where only REST is allowed. The repo comes from `-R`, `$PM_REPO`, or the
`origin` remote. `pm init` creates (or updates) the labels.
