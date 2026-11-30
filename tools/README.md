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

## `fetch_playrates.py` — per-Leader card play rates

```bash
python3 tools/fetch_playrates.py --days 90 --cache /tmp/opcg-limitless
```

Pulls One Piece tournaments from the public [Limitless TCG API](https://docs.limitlesstcg.com/developer.html)
(no key, ≤ 50 requests / 5 min; the script spaces requests ~6.5 s apart, so a
90-day run takes ~20–30 minutes; re-runs with `--cache` are instant). Every
Limitless event records its platform: events played on **OPTCGSim**
(`platform: SIM`) count as OPTCGSim data, all others as tournament data.

For each Leader, a card's **play rate** = share of that Leader's decklists
that run ≥ 1 copy. We also store the average copies when played and the rate split by source.

Events that publish only each player's Leader and record, not the list (most
ChinoizeCups), are still used: they count towards each Leader's appearances
(`entries`, split into `tournamentEntries` / `simEntries`) and its
`wins` / `losses` / `ties`. The apps order the Leader picker by appearances.
They never count towards card play rates, which use full decklists only
(`decks` / `cards`). Output: `OnePieceTCG/OnePieceTCG/PlayRates/playrates.json`.

Limits of the data:
- OPTCGSim itself publishes no match, deck or ladder statistics, so only
  OPTCGSim *tournaments* hosted on Limitless are covered, not casual or ranked SIM games.
- Some events (e.g. most ChinoizeCups) publish only each player's Leader, not
  the list; those inform Leader popularity and win rate but not card play rates.
- Events with non-standard rules (`EXTRA`, `CUSTOM` formats) and events with fewer
  than `--min-players` (default 8) players are excluded.
- Leaders with few sampled lists have noisy rates; the app shows the sample size.

Re-run both scripts after each set release / ban-list update and commit the output.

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
files are skipped, so re-runs only fetch new cards. The GitHub Pages deploy
runs it automatically (with a cache), and fails rather than publishing if more
than 5% of cards have no art. Needs Pillow. The native apps load art directly
from Bandai and don't need this.
