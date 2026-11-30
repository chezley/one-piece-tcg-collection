# OnePieceTCG (Android)

Kotlin + Jetpack Compose Android app (minSdk 26 / compileSdk 35) for logging
a One Piece TCG collection.

## Structure

- `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml` —
  Gradle project setup using a version catalog.
- `app/` — the single application module, `src/main/java/com/chezley/onepiecetcg/`:
  - `MainActivity.kt` — entry point: seeds the catalog in the background and
    hosts the Compose UI with the theme chosen in Settings.
  - `AppGraph.kt` / `AppSettings.kt` — app-wide singletons (database,
    repositories, bundled play rates) and small preferences (theme, Quick
    buy marketplace, Collection sort).
  - `navigation/` — the five bottom-nav tabs (`OnePieceDestination`: Browse,
    Decks, Collection, Stats, Settings — same order as the website and iOS)
    and the `cardDetail/{cardId}` and `deck/{deckId}` routes (`RootScaffold`).
  - `domain/` — plain Kotlin ports of the shared logic, unit-tested on the
    JVM with the same cases as the website and iOS: `DeckRules`, `PlayRates`,
    `Printings` (alternate arts), `QuickBuy` (Cardmarket / TCGplayer lists),
    `CardSearch` (Browse filters), `CollectionList`, `CollectionStats` and
    `Backup` (the backup file shared with the website and iOS). Each names
    the web / Swift file it mirrors: change them together.
  - `data/` — Room persistence (`db/`, schema version 2 with
    `Migrations.MIGRATION_1_2` keeping existing collections), domain models
    (`model/`), repositories (`repository/`: `CardRepository`,
    `DeckRepository`, `BackupRepository`) and the `CatalogLoader`.
  - `ui/` — Compose screens: `screens/` (Browse, card detail, Collection,
    Stats, Settings), `decks/` (deck list, Leader picker, deck builder with
    play rates, art picker, Quick buy) and shared `components/`. Card art
    loads from the official card list with Coil; while loading (or offline)
    cards show as colored tiles.
- Catalog data: there is no copy in this module. The `syncCatalogAssets`
  task in `app/build.gradle.kts` copies the iOS app's bundled catalog
  (`../OnePieceTCG/OnePieceTCG/CatalogData/*.json`) and play rates into the
  APK's assets at build time, the same files the website syncs, so all three
  platforms ship identical data. `CatalogLoader` upserts every set on launch
  (new cards inserted, existing ones refreshed; owned cards and decks are
  never touched).

## Build & run

```bash
cd android
./gradlew assembleDebug
```

Open the `android/` directory in Android Studio to run on a device or
emulator directly.

## Test

```bash
cd android
./gradlew test
```

- `domain/` tests are plain JVM tests mirroring the website's and iOS tests.
- Repository, catalog, view-model and migration tests use Robolectric with
  Room (in-memory, or real v1 / v2 databases for `MigrationTest`).
- `AppSmokeTest` runs the whole app under Robolectric and walks every tab:
  Browse → a card page (copies per printing, alternate arts), building a
  deck (Leader picker, adding cards, choosing an alternate art, Quick buy),
  Collection, Stats and Settings.

## What's here

The same features as the website and the iOS app: **Browse** (catalog grid,
search and filters), **card detail** (alternate arts, copies per printing
(standard or alternate art) with a standard / alt-art total,
stats, effect, play rates), **Decks** (Leader picker sorted by play rate,
50-card deck builder with tournament / OPTCGSim play rates and rule
validation, alternate art per card, Quick buy to Cardmarket / TCGplayer,
copy list), **Collection** (one row per card and printing, card condition isn't
tracked; search, sort, standard / alternate-art filter, steppers with the
card's total across printings), **Stats** (completion
by color, category, rarity and set) and **Settings** (theme, backup export /
import in the format shared with the website and iOS, delete all data,
catalog info, version).
