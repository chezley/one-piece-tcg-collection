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

Hosted on Cloudflare Workers in three stages (`wrangler.jsonc`):
Testing (`testing` branch, private), Staging (`staging`, private) and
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
  site and unofficial OPTCG.GG spoilers marked "via OPTCG.GG", list or grid) and links to
  Bandai's reveal site, card list and product page (and OPTCG.GG's spoilers), from `public/data/spoilers.json` (synced from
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
Android apps (same JSON, printings included; `src/lib/backup.ts`). There is no
account sync with the phone apps yet: that needs the backend that is still
TBD in the root README.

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
